package com.example.StocktKtService.service.reptilecallv2

import com.example.StocktKtService.client.reptilecallv2.AkshareClient
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.model.reptilecallv2.SyncLedgerTaskType
import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockPriceDailyEntity
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockPriceDailyMapper
import org.springframework.stereotype.Service

/**
 * 每日指标 v2 的同步：拉 tushare daily_basic → 落 stock_price_daily_v2。
 *
 * 与 v1 的 [com.example.StocktKtService.service.reptilecall.StockPriceHistoryService]
 * 的分工：
 * - v1 是「查库算缺口 → 只补增量」，因为它对接的腾讯接口按股票取、且有复权三桶；
 * - v2 是「入参给什么就拉什么」，只做一次 upsert —— tushare daily_basic 的定位是
 *   「按交易日同步当日全市场指标」，增量由调用方按 tradeDate 逐日推进（每日只拉一天，
 *   不需要算水位线；补历史才传 startDate/endDate）。
 * 两条链路写的是两张表（stock_price_daily / stock_price_daily_v2），互不影响。
 *
 * 一个必须记住的口径差别：daily_basic **不返回开高低收与成交量额**，
 * 只有收盘价 + 换手/量比 + PE/PB/PS/股息率 + 股本市值。要 K 线数据得另接 daily。
 *
 * 三个刻意的设计：
 * 1. **不加 @Transactional**：方法体里有读超时 20s 的 HTTP 调用，包事务等于占住一个
 *    Hikari 连接最长 20 秒；每批 upsert 是单条 multi-values INSERT，本身原子且幂等可重跑。
 * 2. **不加互斥锁**：本接口的入参是「哪只股票 / 哪天」，两次不同的调用本来就该并行
 *    （例如同时补两只股票的历史）。加一把全局锁会把互不相关的请求挡在 409 上，
 *    而重复的同一请求最多只是多打一次上游 —— upsert 幂等，不会写坏数据。
 *    v2 的关键指标/股票列表加锁，是因为它们都是「整表/整期全市场」的无参调用，
 *    两次并发没有意义；这里不是那个场景。
 * 3. **先校验再打上游**：日期格式、区间顺序、ts_code 格式都在本地挡掉。
 *    一次上游调用就是一次真实爬虫请求，白打一次的代价比本地正则高得多。
 *
 * bean 名显式写成 stockPriceSyncServiceV2：与 v1 的 service 不冲突，
 * 且 v2 后续还会加同类 service，显式命名省得到时候排查 bean 名。
 */
@Service("stockPriceSyncServiceV2")
class StockPriceSyncService(
    private val akshareClient: AkshareClient,
    private val stockPriceDailyMapper: StockPriceDailyMapper,
    private val ledger: SyncLedgerService
) {

    private val log = logger()

    /**
     * 同步每日指标（v2）。
     *
     * 参数组合与 Python 侧一致，全都不传表示「最近一个交易日的全市场」：
     * - [tsCode]    ：单只股票，如 600519.SH；**只传它时上游只给最近 1 个交易日**，
     *                 要历史必须同时给 startDate / endDate
     * - [tradeDate] ：指定交易日，如 20261209；非交易日上游返回空列表（不报错）
     * - [startDate] / [endDate]：区间；与 tsCode 搭配是「单只股票的一段指标序列」
     *
     * 出参与其它同步接口同一套 [SyncResult]：total 是上游原始行数，
     * saved 是过滤去重后可入库的行数，skipped 是脏行 + 重复行的合计。
     * total = saved + skipped 恒成立，据此能判断有没有丢数据。
     *
     * @throws com.example.StocktKtService.common.exception.BizException 入参非法（400）、
     *         上游不可用（502）
     */
    fun syncStockPrice(
        tsCode: String?,
        tradeDate: String?,
        startDate: String?,
        endDate: String?
    ): SyncResult {
        val code = TsCode.require(tsCode)
        val reqTradeDate = CompactDate.require(tradeDate, "tradeDate")
        val reqStartDate = CompactDate.require(startDate, "startDate")
        val reqEndDate = CompactDate.require(endDate, "endDate")
        CompactDate.requireAscending(reqStartDate, reqEndDate, "startDate", "endDate")

        // 校验留在记账之外：400 是调用方入参问题，记进账本只会制造噪音，
        // 真正需要追溯的是「打过上游且失败了」的那些次。
        return ledger.record(
            taskType = SyncLedgerTaskType.PRICE_DAILY,
            batchId = null,
            taskKey = SyncLedgerService.keyOf(code, reqTradeDate, reqStartDate, reqEndDate)
        ) {
            doSyncStockPrice(code, reqTradeDate, reqStartDate, reqEndDate)
        }
    }

    /** 实际拉取与落库；入参已由 [syncStockPrice] 校验，记账与重试由账本服务包在外面 */
    private fun doSyncStockPrice(
        code: String?,
        reqTradeDate: String?,
        reqStartDate: String?,
        reqEndDate: String?
    ): SyncResult {
        val started = System.currentTimeMillis()

        // 1) 拉取：指标原样接收，不做单位换算（万股 / 万元 / 百分数）
        val data = akshareClient.getStockPriceDailyBasic(code, reqTradeDate, reqStartDate, reqEndDate)

        // 触顶说明上游可能截断了数据（跨多日 × 全市场时尤甚，实测跨 2 天就触顶），先留明确痕迹
        if (data.truncated == true) {
            log.warn(
                "每日指标(v2) 上游返回触及单次上限 6000 行，数据可能不完整 tsCode={} tradeDate={} range={}~{}",
                code ?: "-", reqTradeDate ?: "-", reqStartDate ?: "-", reqEndDate ?: "-"
            )
        }

        val raw = data.items ?: emptyList()

        // 2) 过滤 + 去重：
        //    · ts_code / trade_date 是唯一键的两半，任一缺失都无法入库；
        //    · 同一批 INSERT 里出现两个相同唯一键会互相干扰，MySQL 对批内重复键的处理
        //      依赖语句内部顺序、结果不可预期，所以显式去重（保留先到的一条）。
        val rows = raw.mapNotNull { item ->
            val tsCodeValue = item.tsCode?.trim().orEmpty()
            val tradeDateValue = CompactDate.toLocalDate(item.tradeDate)
            if (tsCodeValue.isEmpty() || tradeDateValue == null) return@mapNotNull null
            StockPriceDailyEntity(
                tsCode = tsCodeValue,
                tradeDate = tradeDateValue,
                closePrice = item.close,
                turnoverRate = item.turnoverRate,
                turnoverRateF = item.turnoverRateF,
                volumeRatio = item.volumeRatio,
                pe = item.pe,
                peTtm = item.peTtm,
                pb = item.pb,
                ps = item.ps,
                psTtm = item.psTtm,
                dvRatio = item.dvRatio,
                dvTtm = item.dvTtm,
                totalShare = item.totalShare,
                floatShare = item.floatShare,
                freeShare = item.freeShare,
                totalMv = item.totalMv,
                circMv = item.circMv
            )
        }.distinctBy { it.tsCode to it.tradeDate }

        log.info(
            "每日指标(v2)整形完成 tsCode={} tradeDate={} range={}~{} raw={} 可入库={} 跳过={}",
            code ?: "全市场", reqTradeDate ?: "-", reqStartDate ?: "-", reqEndDate ?: "-",
            raw.size, rows.size, raw.size - rows.size
        )

        // 3) 空数据保护：上游抽风返回空时直接返回，绝不往下走。
        //    非交易日拉指定 tradeDate 也会走到这里，属于正常情况（一条日志 + saved=0 即可）。
        if (rows.isEmpty()) {
            val cost = System.currentTimeMillis() - started
            log.warn(
                "每日指标(v2) 无可落库数据 tsCode={} tradeDate={} range={}~{} raw={} cost={}ms",
                code ?: "全市场", reqTradeDate ?: "-", reqStartDate ?: "-", reqEndDate ?: "-",
                raw.size, cost
            )
            return SyncResult(
                total = raw.size,
                saved = 0,
                skipped = raw.size,
                batches = 0,
                costMs = cost
            )
        }

        // 4) 分批落库：500 条一批。单条 18 列，500 条约 40KB，远低于 max_allowed_packet
        val batches = rows.chunked(UPSERT_BATCH_SIZE)
        var affected = 0
        batches.forEachIndexed { idx, batch ->
            affected += stockPriceDailyMapper.upsertBatch(batch)
            log.info("每日指标(v2)落库批次 {}/{} size={}", idx + 1, batches.size, batch.size)
        }

        val cost = System.currentTimeMillis() - started
        // affected 只适合放日志：MySQL 对 ON DUPLICATE KEY UPDATE 的计数是
        // 新增 1 / 更新 2 / 值未变 0，不能当「写入条数」用（与其它同步接口同一口径）。
        log.info(
            "每日指标(v2)落库完成 tsCode={} tradeDate={} total={} saved={} skipped={} batches={} affected={} cost={}ms",
            code ?: "全市场", reqTradeDate ?: "-", raw.size, rows.size, raw.size - rows.size,
            batches.size, affected, cost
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
