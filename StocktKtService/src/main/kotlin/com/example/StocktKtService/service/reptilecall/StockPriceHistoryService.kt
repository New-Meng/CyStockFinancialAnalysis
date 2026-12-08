package com.example.StocktKtService.service.reptilecall

import com.example.StocktKtService.client.AkshareClient
import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.model.reptilecall.toLocalDateOrNull
import com.example.StocktKtService.mybatis.entity.reptilecall.StockPriceDailyEntity
import com.example.StocktKtService.mybatis.mapper.reptilecall.StockPriceDailyMapper
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap

/**
 * 历史股价增量落库：查库算缺口 → 三方取数补缺口 → upsert 写 stock_price_daily。
 *
 * 与 StockDataSyncService.syncStockPrice 的分工：
 * - syncStockPrice 是「按指定区间同步一次」，入参给什么就拉什么；
 * - 本类负责把「库里已有什么」算清楚，只补缺口（用户没传起点时还要负责给出默认起点）。
 * 两条链路写的是同一张表、同一个唯一索引，彼此幂等，可以混着用。
 *
 * 三个关键设计：
 * 1. **增量起点由库决定**（见 [fetchHistory] 里的 fetchStart）：
 *    历史股价不会变，已经入库的部分不再回填，只从最近一次数据的交易日往后补。
 * 2. **库覆盖到 endDate 就不调三方**：库里最新交易日 >= endDate 时，
 *    连一次上游请求都不发——既省掉一次真实爬虫，也避免「结尾那天价格还没出来」时反复空转。
 * 3. **不加 @Transactional**：方法体里有读超时 20s 的 HTTP 调用，包进事务等于一个请求
 *    占住一个数据库连接最长 20 秒（Hikari 池只有 10 个连接）。每批 upsert 是单条
 *    multi-values INSERT，本身原子，且幂等可重跑，不需要跨批事务。
 */
@Service
class StockPriceHistoryService(
    private val akshareClient: AkshareClient,
    private val stockPriceDailyMapper: StockPriceDailyMapper,
    private val fullSyncGuard: StockFullSyncGuard,
) {

    private val log = logger()

    /**
     * 正在拉取的股票（key = code|adjust）。
     *
     * 用「按股票」的集合而不是一个全局 AtomicBoolean：本接口是查询类，
     * 一只股票在拉取时不该把其他股票的请求一起挡在 409 上。
     * 同一个 code 的并发请求本来也是在做同一件事，串行没有收益、只会放大上游压力。
     *
     * 单实例有效；多实例部署要靠 Redis 锁（与项目里其它 AtomicBoolean 是同一类遗留问题）。
     */
    private val inflight: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * 获取历史股价（增量落库），只返回落库统计。
     *
     * 流程：
     * 1. 校验入参（代码归一化、复权白名单、区间合法性），非法直接 400，不打上游；
     * 2. 查库里这只股票在该复权口径下的最新交易日；
     * 3. 算增量起点：有数据 → 从最近一次数据的交易日续拉（用户显式指定了更晚的日期则按用户的）；
     *    没有数据 → 用户没传 startDate 就从 2015-01-01 起拉全量；
     * 4. 库里已覆盖到 endDate 就跳过上游；否则拉取并 upsert；
     * 5. 返回本次落库统计（与其它同步接口同一套 SyncResult 口径，saved 就是「更新了多少条」）。
     *
     * 为什么不回明细：日线是「一次拉十年」的量级（单只 2500+ 行），
     * 塞进响应体既没必要也容易把网关响应打爆；要明细直接查 stock_price_daily。
     *
     * @param startDate 开始日期，null 表示由「库里最近一次数据」或默认 2015-01-01 决定
     * @param endDate 结束日期，null 表示今天
     * @param adjust 复权方式：'' 不复权 / qfq 前复权 / hfq 后复权
     */
    fun fetchHistory(
        symbol: String,
        startDate: LocalDate?,
        endDate: LocalDate?,
        adjust: String
    ): SyncResult {
        val code = StockRequestValidator.requireCode(symbol)
        val normalizedAdjust = StockRequestValidator.requireAdjust(adjust)
        val end = endDate ?: LocalDate.now()
        StockRequestValidator.requireRange(startDate, end)
        // 全量同步（股东户数/分红/关键指标/日线）正在跑这只股票时，别再从本接口并发打一次上游
        ensureNotFullSyncing(code)

        val key = "$code|$normalizedAdjust"
        if (!inflight.add(key)) {
            throw BizException.conflict("股票 $code 的历史股价正在拉取中，请稍后再试")
        }
        try {
            val started = System.currentTimeMillis()
            val dbLastTradeDate = stockPriceDailyMapper.selectMaxTradeDate(code, normalizedAdjust)
            val requestedStart = startDate ?: DEFAULT_START_DATE

            // 增量起点：
            // - 库里没有数据 → 按用户起点（没传就是 2015-01-01）全量拉；
            // - 库里有数据   → 从最近一次数据那天（含）往后拉。带上当天而不是 plusDays(1)，
            //   是为了顺手补齐「上次拉到一半/当天数据当时还没出全」的边界；upsert 值不变时
            //   MySQL 计 0 行更新，不会真的改动历史数据。
            val fetchStart =
                if (dbLastTradeDate != null && !requestedStart.isAfter(dbLastTradeDate)) dbLastTradeDate
                else requestedStart

            // 库内已经覆盖到 end（历史股价不会变）：一次上游都不发
            val covered = dbLastTradeDate != null && !dbLastTradeDate.isBefore(end)
            if (covered) {
                val cost = System.currentTimeMillis() - started
                log.info(
                    "历史股价 命中库内数据 code={} adjust={} dbLast={} end={}，跳过上游调用 cost={}ms",
                    code, normalizedAdjust, dbLastTradeDate, end, cost
                )
                return SyncResult(total = 0, saved = 0, skipped = 0, batches = 0, costMs = cost)
            }
            return fetchAndSave(code, fetchStart, end, normalizedAdjust, started)
        } finally {
            inflight.remove(key)
        }
    }

    /**
     * 调三方拉 [start, end] 的日线并落库，返回落库统计。
     *
     * 与 syncStockPrice 的整形口径一致：
     * - 日期解析不出来（三方脏行）跳过并计数，不打断整批；
     * - 同一交易日的重复行按 tradeDate 去重，否则一条 INSERT 里出现两个相同唯一键会互相干扰；
     * - 前复权出现负价格只告警不修正（腾讯接口是减法式复权，早年数据已知问题）。
     */
    private fun fetchAndSave(
        code: String,
        start: LocalDate,
        end: LocalDate,
        adjust: String,
        started: Long
    ): SyncResult {
        val data = akshareClient.getStockPrice(
            symbol = code,
            startDate = start.format(ISO_DATE),
            endDate = end.format(ISO_DATE),
            adjust = adjust
        )
        // 上游只是把入参原样回显（Python 侧 adjust=adjust），落库一律用本地归一化值，
        // 避免「写进一个复权桶、按另一个桶查」。回显不一致只留痕，不改行为。
        if (data.adjust.trim().lowercase() != adjust) {
            log.warn("历史股价 三方回显 adjust={} 与入参 {} 不一致 code={}", data.adjust, adjust, code)
        }

        val raw = data.items ?: emptyList()
        val rows = raw.mapNotNull { item ->
            val tradeDate = item.date.toLocalDateOrNull() ?: return@mapNotNull null
            StockPriceDailyEntity(
                code = code,
                tradeDate = tradeDate,
                adjust = adjust,
                openPrice = item.open,
                closePrice = item.close,
                highPrice = item.high,
                lowPrice = item.low,
                volume = item.volume,
                turnover = item.turnover,
                amount = item.amount
            )
        }.distinctBy { it.tradeDate }

        if (rows.isEmpty()) {
            val cost = System.currentTimeMillis() - started
            log.warn(
                "历史股价 无可落库数据 code={} range={}~{} adjust={} raw={} cost={}ms",
                code, start, end, adjust, raw.size, cost
            )
            return SyncResult(
                total = raw.size,
                saved = 0,
                skipped = raw.size,
                batches = 0,
                costMs = cost
            )
        }

        if (adjust == "qfq" && rows.any { (it.closePrice ?: BigDecimal.ZERO) < BigDecimal.ZERO }) {
            log.warn(
                "历史股价 前复权出现负价格 code={} rows={}（腾讯减法式复权已知问题，勿用该序列算收益率）",
                code, rows.size
            )
        }

        val batches = rows.chunked(UPSERT_BATCH_SIZE)
        batches.forEachIndexed { idx, batch ->
            stockPriceDailyMapper.upsertBatch(batch)
            log.info("历史股价 落库批次 {}/{} size={}", idx + 1, batches.size, batch.size)
        }

        val cost = System.currentTimeMillis() - started
        // saved 是「提交给数据库的行数」，不是 MySQL 的 affected：
        // 后者新增算 1、更新算 2、值未变算 0，无法反推真实条数（与其它同步接口同一口径）。
        log.info(
            "历史股价 落库完成 code={} range={}~{} adjust={} raw={} saved={} skipped={} batches={} cost={}ms",
            code, start, end, adjust, raw.size, rows.size, raw.size - rows.size, batches.size, cost
        )
        return SyncResult(
            total = raw.size,
            saved = rows.size,
            skipped = raw.size - rows.size,
            batches = batches.size,
            costMs = cost
        )
    }

    /**
     * 全量同步进行中的同 code 调用：不执行，直接返回可读提示。
     *
     * 与 StockDataSyncService 里的同名判断保持一致（那里是 private，无法复用）：
     * 本接口同样会打这只股票的上游，没有理由在全量同步跑着的时候再并发一次。
     */
    private fun ensureNotFullSyncing(code: String) {
        if (fullSyncGuard.isFullSyncing(code) && !fullSyncGuard.isCurrentThreadOwner(code)) {
            throw BizException.conflict(
                "股票 $code 正在执行全量同步，本次历史股价查询未执行，请等全量同步结束后再试"
            )
        }
    }

    private companion object {
        /**
         * 没有历史数据、用户也没传开始时间时的默认起点。
         *
         * 2015-01-01 是「A 股这十年的完整行情」的经验起点：再往前拉收益有限，
         * 而且早年数据在腾讯接口上缺口较多（停牌/退市整理期）。
         */
        val DEFAULT_START_DATE: LocalDate = LocalDate.of(2015, 1, 1)

        /** 单批写入条数，配合 JDBC 的 rewriteBatchedStatements=true 生效 */
        const val UPSERT_BATCH_SIZE = 500

        val ISO_DATE: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    }
}
