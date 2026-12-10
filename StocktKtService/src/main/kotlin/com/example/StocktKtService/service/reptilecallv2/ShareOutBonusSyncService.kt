package com.example.StocktKtService.service.reptilecallv2

import com.example.StocktKtService.client.reptilecallv2.AkshareClient
import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.model.reptilecallv2.SyncLedgerTaskType
import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockShareOutBonusEntity
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockShareOutBonusMapper
import org.springframework.stereotype.Service
import java.time.LocalDate

/**
 * 分红送股 v2 的同步：拉 tushare dividend → 落 stock_share_out_bonus_v2。
 *
 * 与 v1 的 StockDataSyncService.syncShareOutBonus 的关系：
 * v1 的入参只有 symbol，表上以 (code, report_period 文本) 为键，一个分红年度压成一行；
 * v2 的键是 (ts_code, end_date, div_proc) —— 同一分红年度的「预披露 / 预案 / 股东大会通过 / 实施」
 * 各占一行。这样「实施」不会被后到的「预案」覆盖，算股息率时能直接筛 div_proc='实施' 取最终方案。
 *
 * 四个刻意的设计：
 * 1. **定位条件必须至少给一个**：上游 tushare 对「全空」直接报参数校验失败。
 *    在本地先挡一次（400 + 明确文案），省掉一次必然失败的上游调用。
 *    [divProc] 不算定位条件 —— 它是 Python 侧在返回结果上做的本地筛选，单独传等于「拉全市场再筛」。
 * 2. **不加 @Transactional**：方法体里有 20s 读超时的 HTTP 调用，包事务等于占住连接；
 *    每批 upsert 本身原子且幂等。
 * 3. **不加互斥锁**：不同入参是不同的查询，并发有意义；重复请求最多多打一次上游。
 * 4. **同一键的重复行去重后计数**：上游对同一 (股票, 年度, 进度) 会给出同一公告日的两条记录，
 *    数值有微差（实测 600519.SH 2025 年报预案：cash_div_tax 28.02423 / 27.993）。
 *    唯一键里不能放 ann_date（放了就等于承认它们是两条数据，表里会永久留重复行），
 *    所以这里保留第一条、把丢弃条数计入 skipped —— 不静默吞掉。
 */
@Service("shareOutBonusSyncServiceV2")
class ShareOutBonusSyncService(
    private val akshareClient: AkshareClient,
    private val stockShareOutBonusMapper: StockShareOutBonusMapper,
    private val ledger: SyncLedgerService
) {

    private val log = logger()

    /**
     * 同步分红送股（v2）。
     *
     * 参数与 Python 侧一致（日期都是 YYYYMMDD）：
     * - [tsCode]      ：单只股票的历史分红（实测 90 行）
     * - [annDate]     ：某公告日全市场的分红公告
     * - [recordDate] / [exDate] / [impAnnDate]：按股权登记日 / 除权除息日 / 实施公告日定位
     * - [divProc]     ：进度过滤（预披露 / 预案 / 股东大会通过 / 实施），只能作为附加条件
     * - [batchId]     ：批次 id，合计同步下传同一个，单次调用传 null 自成一批
     * - [minEndDate]  ：落库下限（含），早于它的分红年度丢弃；合计同步默认 2015-01-01
     *
     * @throws com.example.StocktKtService.common.exception.BizException 缺少定位条件 / 格式不对（400）、
     *         上游不可用（502）
     */
    fun syncShareOutBonus(
        tsCode: String?,
        annDate: String?,
        recordDate: String?,
        exDate: String?,
        impAnnDate: String?,
        divProc: String?,
        batchId: String? = null,
        minEndDate: LocalDate? = null
    ): SyncResult {
        val code = TsCode.require(tsCode)
        val reqAnnDate = CompactDate.require(annDate, "annDate")
        val reqRecordDate = CompactDate.require(recordDate, "recordDate")
        val reqExDate = CompactDate.require(exDate, "exDate")
        val reqImpAnnDate = CompactDate.require(impAnnDate, "impAnnDate")
        val reqDivProc = divProc?.trim()?.takeIf { it.isNotEmpty() }

        // 上游对全空的定位条件直接报「参数校验失败」，本地先挡：给出的 400 文案比 tushare 的英文报错有用
        if (listOfNotNull(code, reqAnnDate, reqRecordDate, reqExDate, reqImpAnnDate).isEmpty()) {
            throw BizException.badRequest(
                "至少需要一个定位条件：tsCode（推荐，如 600519.SH）、annDate、recordDate、exDate 或 impAnnDate；" +
                    "divProc 只能作为附加过滤条件"
            )
        }

        val started = System.currentTimeMillis()

        // 期号里带上 divProc：同一只股票按「实施」和「预案」各调一次时，
        // 若只拼 tsCode，账本里两次会撞同一个唯一键、后一次覆盖前一次。
        return ledger.record(
            taskType = SyncLedgerTaskType.SHARE_OUT_BONUS,
            batchId = batchId,
            taskKey = SyncLedgerService.keyOf(
                code, reqAnnDate, reqRecordDate, reqExDate, reqImpAnnDate, reqDivProc
            )
        ) {
            doSyncShareOutBonus(
                code, reqAnnDate, reqRecordDate, reqExDate, reqImpAnnDate, reqDivProc, minEndDate
            )
        }
    }

    /**
     * 实际拉取与落库；入参已由 [syncShareOutBonus] 校验。
     *
     * **internal 而非 private**：增量同步（StockIncrementalSyncService）按公告日 / 实施公告日
     * 逐日拉全市场时复用它。那两个通道必须各自记账（两条通道漏一条就永久丢数据），
     * 而公开方法的定位条件校验（至少一个）在这里已经天然满足，所以直接走内部方法。
     */
    internal fun doSyncShareOutBonus(
        code: String?,
        reqAnnDate: String?,
        reqRecordDate: String?,
        reqExDate: String?,
        reqImpAnnDate: String?,
        reqDivProc: String?,
        minEndDate: LocalDate?
    ): SyncResult {
        val started = System.currentTimeMillis()

        // 1) 拉取：日期原样透传，不做格式转换
        val data = akshareClient.getShareOutBonus(
            code, reqAnnDate, reqRecordDate, reqExDate, reqImpAnnDate, reqDivProc
        )

        // 上游单次上限 3000 行：按公告日拉全市场很容易触顶，数据可能缺股票
        if (data.truncated == true) {
            log.warn(
                "分红送股(v2) 上游返回触及单次上限 3000 行，数据可能不完整 tsCode={} annDate={}，" +
                    "建议加 ts_code 或收窄日期条件",
                code ?: "-", reqAnnDate ?: "-"
            )
        }

        val raw = data.items ?: emptyList()

        // 2) 过滤 + 去重：
        //    · ts_code / end_date 缺失的行无法入库（唯一键，且 end_date NOT NULL）；
        //    · 其余日期为空是业务语义（方案还没走到那一步），照常落 NULL，不跳过；
        //    · div_proc 为空时落空串：唯一键里的 NULL 不参与去重（MySQL 允许多行 NULL），
        //      一旦上游漏给进度，重复同步就会不断插新行，所以实体侧统一成 ""；
        //    · minEndDate 之外的分红年度（默认 2015 年前）丢弃并单独计数 —— 与「缺键」「重复」
        //      分开计，否则合计同步日志里的「跳过 50 行」看不出是脏数据还是被门槛挡掉的。
        var beforeFloor = 0
        val rows = raw.mapNotNull { item ->
            val tsCodeValue = item.tsCode?.trim().orEmpty()
            val endDateValue = CompactDate.toLocalDate(item.endDate)
            if (tsCodeValue.isEmpty() || endDateValue == null) return@mapNotNull null
            if (minEndDate != null && endDateValue.isBefore(minEndDate)) {
                beforeFloor++
                return@mapNotNull null
            }
            StockShareOutBonusEntity(
                tsCode = tsCodeValue,
                endDate = endDateValue,
                divProc = item.divProc?.trim().orEmpty(),
                annDate = CompactDate.toLocalDate(item.annDate),
                stkDiv = item.stkDiv,
                stkBoRate = item.stkBoRate,
                stkCoRate = item.stkCoRate,
                cashDiv = item.cashDiv,
                cashDivTax = item.cashDivTax,
                recordDate = CompactDate.toLocalDate(item.recordDate),
                exDate = CompactDate.toLocalDate(item.exDate),
                payDate = CompactDate.toLocalDate(item.payDate),
                divListdate = CompactDate.toLocalDate(item.divListdate),
                impAnnDate = CompactDate.toLocalDate(item.impAnnDate),
                baseDate = CompactDate.toLocalDate(item.baseDate),
                baseShare = item.baseShare
            )
        }.distinctBy { Triple(it.tsCode, it.endDate, it.divProc) }

        val stockCount = rows.mapTo(HashSet()) { it.tsCode }.size
        log.info(
            "分红送股(v2)整形完成 tsCode={} annDate={} divProc={} raw={} 可入库={} 跳过={}（其中 <{} 共{}行）股票数={}",
            code ?: "全市场", reqAnnDate ?: "-", reqDivProc ?: "-",
            raw.size, rows.size, raw.size - rows.size, minEndDate ?: "-", beforeFloor, stockCount
        )

        // 3) 空数据保护：上游抽风返回空时直接返回，绝不往下走。
        //    divProc 传了但不存在的进度（如早期年份没有「预披露」）也会走到这里，属正常情况。
        if (rows.isEmpty()) {
            val cost = System.currentTimeMillis() - started
            log.warn(
                "分红送股(v2) 无可落库数据 tsCode={} annDate={} divProc={} raw={} cost={}ms",
                code ?: "全市场", reqAnnDate ?: "-", reqDivProc ?: "-", raw.size, cost
            )
            return SyncResult(
                total = raw.size,
                saved = 0,
                skipped = raw.size,
                batches = 0,
                costMs = cost
            )
        }

        // 4) 分批落库：500 条一批（16 列，单批约 60KB，远低于 max_allowed_packet）
        val batches = rows.chunked(UPSERT_BATCH_SIZE)
        var affected = 0
        batches.forEachIndexed { idx, batch ->
            affected += stockShareOutBonusMapper.upsertBatch(batch)
            log.info("分红送股(v2)落库批次 {}/{} size={}", idx + 1, batches.size, batch.size)
        }

        val cost = System.currentTimeMillis() - started
        log.info(
            "分红送股(v2)落库完成 tsCode={} annDate={} total={} saved={} skipped={} 股票数={} batches={} affected={} table_rows={} cost={}ms",
            code ?: "全市场", reqAnnDate ?: "-", raw.size, rows.size, raw.size - rows.size,
            stockCount, batches.size, affected, stockShareOutBonusMapper.countAll(), cost
        )
        return SyncResult(
            total = raw.size,
            saved = rows.size,
            skipped = raw.size - rows.size,
            batches = batches.size,
            costMs = cost
        )
    }

    private companion object {
        /** 单批写入条数，配合 JDBC 的 rewriteBatchedStatements=true 生效 */
        const val UPSERT_BATCH_SIZE = 500
    }
}
