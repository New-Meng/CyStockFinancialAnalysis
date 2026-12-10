package com.example.StocktKtService.service.reptilecallv2

import com.example.StocktKtService.client.reptilecallv2.AkshareClient
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.model.reptilecallv2.SyncLedgerTaskType
import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockShareholderTotalEntity
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockShareholderTotalMapper
import org.springframework.stereotype.Service
import java.time.LocalDate

/**
 * 历史股东户数 v2 的同步：拉 tushare stk_holdernumber → 落 stock_shareholder_total_v2。
 *
 * 与 v1 的 StockDataSyncService.syncShareholderTotal 的关系：
 * v1 一次只同步一只股票（东财接口按 code 取，返回 13 列衍生指标）；
 * v2 的入参是「按股票」或「按公告日区间」或「按报告期末」，一次可能返回全市场数千行。
 * 两张表、两套字段，没有可复用的整形逻辑，所以单开一个 service。
 *
 * **两个名字相近的入参必须分清**（上游 tushare 原样定义，这里不合并、不改名）：
 * - [enddate]（注意没有下划线）：**截止日期（报告期末）**，如 20260930；
 * - [endDate]：**公告结束日期**，与 [startDate] 组成公告日区间。
 *
 * 三个刻意的设计：
 * 1. **不加 @Transactional**：方法体里有 20s 读超时的 HTTP 调用，包事务等于占住连接；
 *    每批 upsert 本身原子且幂等。
 * 2. **不加互斥锁**：入参不同就是不同的查询（按股票 / 按区间），并发有意义；
 *    重复的同一请求最多多打一次上游。理由与 StockPriceSyncService 相同。
 * 3. **holder_num 为空照存 NULL**：上游偶发给空值。写 0 会让「未知」变成「零股东」，
 *    之后的户均持股、环比变化全被带偏；NULL 至少能让下游用 IS NULL 区分出来。
 */
@Service("shareholderTotalSyncServiceV2")
class ShareholderTotalSyncService(
    private val akshareClient: AkshareClient,
    private val stockShareholderTotalMapper: StockShareholderTotalMapper,
    private val ledger: SyncLedgerService
) {

    private val log = logger()

    /**
     * 同步历史股东户数（v2）。
     *
     * 参数组合与 Python 侧一致：
     * - [tsCode]    ：单只股票的全部历史（实测 108 行，按报告期倒序）
     * - [enddate]   ：某个报告期末（全市场约 5500 行）
     * - [annDate]   ：某公告日的全市场
     * - [startDate] + [endDate]：按**公告日**区间过滤
     * - 全不传：全市场最新一批
     *
     * @param batchId     批次 id：合计同步（StockAllSyncService）会下传同一个 id，
     *                    让 5 千多只股票的成绩归到同一批；单次调用传 null 就自成一批
     * @param minEndDate  落库下限（含）：报告期末早于它的行直接丢弃。
     *                    合计同步默认传 2015-01-01，把上游返回的 2001~2014 历史挡在库外。
     *                    **刻意不在上游参数上过滤**：tushare 的 start_date 指的是公告日，
     *                    与「报告期末 >= 2015」不是同一个语义，用参数过滤会漏掉
     *                    「2015 年前报告期、2015 年后更正公告」这类行。
     * @throws com.example.StocktKtService.common.exception.BizException 入参非法（400）、上游不可用（502）
     */
    fun syncShareholderTotal(
        tsCode: String?,
        annDate: String?,
        enddate: String?,
        startDate: String?,
        endDate: String?,
        batchId: String? = null,
        minEndDate: LocalDate? = null
    ): SyncResult {
        val code = TsCode.require(tsCode)
        val reqAnnDate = CompactDate.require(annDate, "annDate")
        val reqEnddate = CompactDate.require(enddate, "enddate")
        val reqStartDate = CompactDate.require(startDate, "startDate")
        val reqEndDate = CompactDate.require(endDate, "endDate")
        CompactDate.requireAscending(reqStartDate, reqEndDate, "startDate", "endDate")

        // 校验留在记账之外：400 是入参问题，打上游之前就挡掉了，不产生「一次失败的同步」
        return ledger.record(
            taskType = SyncLedgerTaskType.SHAREHOLDER_TOTAL,
            batchId = batchId,
            taskKey = SyncLedgerService.keyOf(code, reqEnddate, reqAnnDate, reqStartDate, reqEndDate)
        ) {
            doSyncShareholderTotal(code, reqAnnDate, reqEnddate, reqStartDate, reqEndDate, minEndDate)
        }
    }

    /**
     * 实际拉取与落库；入参已由 [syncShareholderTotal] 校验。
     *
     * **internal 而非 private**：增量同步（StockIncrementalSyncService）按公告日拉全市场时，
     * 需要复用同一套「整形 + 去重 + 分批 upsert」，但记账要记在「哪一天」这个粒度上，
     * 所以由调用方自己包 ledger.record，这里只做数据搬运。
     * 放在同包同模块内可见，不对外暴露。
     */
    internal fun doSyncShareholderTotal(
        code: String?,
        reqAnnDate: String?,
        reqEnddate: String?,
        reqStartDate: String?,
        reqEndDate: String?,
        minEndDate: LocalDate?
    ): SyncResult {
        val started = System.currentTimeMillis()

        // 1) 拉取：ts_code / 两个日期语义原样透传，不在客户端做任何改写
        val data = akshareClient.getShareholderTotal(code, reqAnnDate, reqEnddate, reqStartDate, reqEndDate)

        // 上游单次上限实测 5500 行，全市场口径极易触顶：数据可能缺股票，必须显式提示
        if (data.truncated == true) {
            log.warn(
                "股东户数(v2) 上游返回触及单次上限 5500 行，数据可能不完整 tsCode={} enddate={} 公告区间={}~{}，" +
                    "建议缩小公告日区间或改用 tsCode / enddate 精确定位",
                code ?: "-", reqEnddate ?: "-", reqStartDate ?: "-", reqEndDate ?: "-"
            )
        }

        val raw = data.items ?: emptyList()

        // 2) 过滤 + 去重：
        //    · ts_code / end_date 是唯一键的两半，缺一个就没法落库（end_date 是 NOT NULL）；
        //    · 同一 (股票, 报告期末) 只留一条：上游在更正公告后可能给出两行，
        //      一批 INSERT 里出现两个相同唯一键会互相干扰，显式去重（保留先到的一条）；
        //    · minEndDate 之外的行（默认 2015 年前）直接丢弃并单独计数。
        //      这个计数必须与「缺键」「重复」分开，否则合计同步的日志里
        //      「跳过 64 行」到底是脏数据还是被 2015 门槛挡掉的，永远说不清。
        var beforeFloor = 0
        val rows = raw.mapNotNull { item ->
            val tsCodeValue = item.tsCode?.trim().orEmpty()
            val endDateValue = CompactDate.toLocalDate(item.endDate)
            if (tsCodeValue.isEmpty() || endDateValue == null) return@mapNotNull null
            if (minEndDate != null && endDateValue.isBefore(minEndDate)) {
                beforeFloor++
                return@mapNotNull null
            }
            StockShareholderTotalEntity(
                tsCode = tsCodeValue,
                endDate = endDateValue,
                annDate = CompactDate.toLocalDate(item.annDate),
                holderNum = item.holderNum
            )
        }.distinctBy { it.tsCode to it.endDate }

        val stockCount = rows.mapTo(HashSet()) { it.tsCode }.size
        log.info(
            "股东户数(v2)整形完成 tsCode={} enddate={} raw={} 可入库={} 跳过={}（其中 <{} 共{}行）股票数={}",
            code ?: "全市场", reqEnddate ?: "-", raw.size, rows.size, raw.size - rows.size,
            minEndDate ?: "-", beforeFloor, stockCount
        )

        // 3) 空数据保护：上游抽风返回空时直接返回，绝不往下走
        if (rows.isEmpty()) {
            val cost = System.currentTimeMillis() - started
            log.warn(
                "股东户数(v2) 无可落库数据 tsCode={} enddate={} raw={} cost={}ms",
                code ?: "全市场", reqEnddate ?: "-", raw.size, cost
            )
            return SyncResult(
                total = raw.size,
                saved = 0,
                skipped = raw.size,
                batches = 0,
                costMs = cost
            )
        }

        // 4) 分批落库：500 条一批（4 列，单批约 10KB，远低于 max_allowed_packet）
        val batches = rows.chunked(UPSERT_BATCH_SIZE)
        var affected = 0
        batches.forEachIndexed { idx, batch ->
            affected += stockShareholderTotalMapper.upsertBatch(batch)
            log.info("股东户数(v2)落库批次 {}/{} size={}", idx + 1, batches.size, batch.size)
        }

        val cost = System.currentTimeMillis() - started
        log.info(
            "股东户数(v2)落库完成 tsCode={} enddate={} total={} saved={} skipped={} 股票数={} batches={} affected={} table_rows={} cost={}ms",
            code ?: "全市场", reqEnddate ?: "-", raw.size, rows.size, raw.size - rows.size,
            stockCount, batches.size, affected, stockShareholderTotalMapper.countAll(), cost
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
