package com.example.StocktKtService.service.reptilecall

import com.example.StocktKtService.client.AkshareClient
import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.model.reptilecall.nullIfPlaceholder
import com.example.StocktKtService.model.reptilecall.toDecimalOrNull
import com.example.StocktKtService.model.reptilecall.toLocalDateOrNull
import com.example.StocktKtService.mybatis.entity.reptilecall.StockFinancialIndicatorEntity
import com.example.StocktKtService.mybatis.entity.reptilecall.StockPriceDailyEntity
import com.example.StocktKtService.mybatis.entity.reptilecall.StockShareOutBonusEntity
import com.example.StocktKtService.mybatis.entity.reptilecall.StockShareholderTotalEntity
import com.example.StocktKtService.mybatis.mapper.reptilecall.StockFinancialIndicatorMapper
import com.example.StocktKtService.mybatis.mapper.reptilecall.StockPriceDailyMapper
import com.example.StocktKtService.mybatis.mapper.reptilecall.StockShareOutBonusMapper
import com.example.StocktKtService.mybatis.mapper.reptilecall.StockShareholderTotalMapper
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean
import java.util.regex.Pattern

/**
 * 四个「三方取数 → 整形 → 落库」的同步任务。
 *
 * 与 ReptileCallService（股票列表）保持同一套做法：本服务不直接爬数据，
 * 只把请求转发给 Python 爬虫服务、做字段整形，再按唯一索引幂等写入。
 *
 * 四个刻意的设计选择：
 * 1. **一个任务一个互斥标记**。四个任务写四张不相关的表，共用一个锁只会让互不相干的
 *    请求互相排队。互斥只防「同一任务被并发重试」这种放大上游压力的场景；
 *    单实例有效，将来多实例部署要换成分布式锁。
 * 2. **不加 @Transactional**。方法体里有读超时 20s 的 HTTP 调用，包进事务等于一个请求
 *    占住一个连接最长 20 秒；Hikari 池只有 10 个连接，几个并发就能把整站拖垮。
 *    每批 upsert 是单条 multi-values INSERT，本身原子，且幂等可重跑，不需要跨批事务。
 * 3. **失败不吞行，只跳过脏行并计数**。缺主键（没日期、没指标名）的行无法幂等落库，
 *    只能跳过，跳过的条数在结果里返回、日志里留痕，避免「同步成功但少了 200 行」这种静默错误。
 * 4. **全量同步进行中，同 code 的单任务调用直接拒绝**（见 [ensureNotFullSyncing]）。
 *    否则全量同步和自己手动补数会同时打同一只股票的上游，白白翻倍压力；
 *    而且这种写入是幂等的，并发跑的收益为零、风险不为零。
 */
@Service
class StockDataSyncService(
    private val akshareClient: AkshareClient,
    private val shareholderTotalMapper: StockShareholderTotalMapper,
    private val stockPriceDailyMapper: StockPriceDailyMapper,
    private val financialIndicatorMapper: StockFinancialIndicatorMapper,
    private val shareOutBonusMapper: StockShareOutBonusMapper,
    private val dbTableProbeService: DbTableProbeService,
    private val fullSyncGuard: StockFullSyncGuard,
) {

    private val log = logger()

    private val shareholderSyncing = AtomicBoolean(false)
    private val priceSyncing = AtomicBoolean(false)
    private val indicatorSyncing = AtomicBoolean(false)
    private val bonusSyncing = AtomicBoolean(false)

    /**
     * 同步股东户数（三方 /get-shareholder-total）。
     *
     * 幂等键 (code, end_date)：同一只股票同一个统计截止日只有一条，
     * 上游每次返回的是全量历史，所以「增量更新」同样靠 upsert 完成。
     */
    fun syncShareholderTotal(symbol: String): SyncResult {
        val requestCode = requireCode(symbol)
        ensureNotFullSyncing(requestCode)
        return guarded(shareholderSyncing, "股东户数同步") {
            val start = System.currentTimeMillis()

            val data = akshareClient.getShareholderTotal(requestCode)
            // 用三方回显的 symbol 做 key：三方会把 sh600519 / 600519.SH 都归一成 600519，
            // 这里跟着归一的走，才能和股票列表表里的 code 对得上。
            val code = data.symbol.trim().ifEmpty { requestCode }
            val raw = data.items ?: emptyList()

            val rows = raw.mapNotNull { item ->
                val endDate = item.endDate.toLocalDateOrNull() ?: return@mapNotNull null
                StockShareholderTotalEntity(
                    code = code,
                    name = item.name.nullIfPlaceholder().orEmpty(),
                    endDate = endDate,
                    intervalChangeRate = item.intervalChangeRate,
                    holderNum = item.holderNum,
                    prevHolderNum = item.prevHolderNum,
                    holderNumChange = item.holderNumChange,
                    holderNumRatio = item.holderNumRatio,
                    avgMarketCap = item.avgMarketCap,
                    avgHoldNum = item.avgHoldNum,
                    totalMarketCap = item.totalMarketCap,
                    totalShares = item.totalShares,
                    shareChange = item.shareChange,
                    changeReason = item.changeReason.nullIfPlaceholder(),
                    noticeDate = item.noticeDate.toLocalDateOrNull()
                )
            }.distinctBy { it.endDate }

            save("股东户数", raw.size, rows, shareholderTotalMapper::upsertBatch, start)
        }
    }

    /**
     * 同步指定区间的日线行情（三方 /get-stock-price）。
     *
     * @param startDate 开始日期，null 表示交给三方默认成当天
     * @param endDate 结束日期，null 表示交给三方默认成当天
     * @param adjust 复权方式：'' 不复权 / qfq 前复权 / hfq 后复权
     */
    fun syncStockPrice(
        symbol: String,
        startDate: LocalDate?,
        endDate: LocalDate?,
        adjust: String
    ): SyncResult {
        val code = requireCode(symbol)
        ensureNotFullSyncing(code)
        return guarded(priceSyncing, "股价同步") {
            val normalizedAdjust = adjust.trim().lowercase()
            if (normalizedAdjust !in ADJUST_VALUES) {
                throw BizException.badRequest("复权方式只支持不传、qfq（前复权）、hfq（后复权）")
            }
            // 本地先挡一次，省掉一次必然失败的上游调用；三方也有同一层校验，属于双保险
            if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
                throw BizException.badRequest("开始日期不能晚于结束日期")
            }

            val start = System.currentTimeMillis()
            val data = akshareClient.getStockPrice(
                symbol = code,
                startDate = startDate?.format(ISO_DATE),
                endDate = endDate?.format(ISO_DATE),
                adjust = normalizedAdjust
            )
            val raw = data.items ?: emptyList()
            // 复权方式以三方回显为准，回显为空就用入参，保证落库的 adjust 和唯一索引一致
            val savedAdjust = data.adjust.trim().lowercase().ifEmpty { normalizedAdjust }

            val rows = raw.mapNotNull { item ->
                val tradeDate = item.date.toLocalDateOrNull() ?: return@mapNotNull null
                StockPriceDailyEntity(
                    code = code,
                    tradeDate = tradeDate,
                    adjust = savedAdjust,
                    openPrice = item.open,
                    closePrice = item.close,
                    highPrice = item.high,
                    lowPrice = item.low,
                    volume = item.volume,
                    turnover = item.turnover,
                    amount = item.amount
                )
            }.distinctBy { it.tradeDate }

            // 腾讯接口是减法式前复权，早年数据会出现负价格（已知数据源问题，不是我们算错）。
            // 不修正、不丢弃，只在日志里留个记号，避免以后有人用 qfq 序列做收益率时被坑。
            if (savedAdjust == "qfq" && rows.any { (it.closePrice ?: BigDecimal.ZERO) < BigDecimal.ZERO }) {
                log.warn("股价 前复权出现负价格 code={} rows={}（腾讯减法式复权已知问题，勿用该序列算收益率）", code, rows.size)
            }

            save("股价", raw.size, rows, stockPriceDailyMapper::upsertBatch, start)
        }
    }

    /**
     * 同步关键指标长表（三方 /stock-data-single）。
     *
     * 数据量级：单只股票约 50 个报告期 × 24 个指标 ≈ 1200 行，按 500 一批共 3 批。
     */
    fun syncStockIndicator(symbol: String): SyncResult {
        val requestCode = requireCode(symbol)
        ensureNotFullSyncing(requestCode)
        return guarded(indicatorSyncing, "关键指标同步") {
            val start = System.currentTimeMillis()

            val data = akshareClient.getStockQuote(requestCode)
            val code = data.symbol.trim().ifEmpty { requestCode }
            val raw = data.items ?: emptyList()

            val rows = raw.mapNotNull { item ->
                val reportDate = item.reportDate.toLocalDateOrNull() ?: return@mapNotNull null
                val metricName = item.metricName.nullIfPlaceholder() ?: return@mapNotNull null
                StockFinancialIndicatorEntity(
                    code = code,
                    reportDate = reportDate,
                    reportName = item.reportName.nullIfPlaceholder(),
                    reportPeriod = item.reportPeriod.nullIfPlaceholder(),
                    quarterName = item.quarterName.nullIfPlaceholder(),
                    metricName = metricName,
                    metricValue = item.value.toDecimalOrNull(),
                    singleValue = item.single.toDecimalOrNull(),
                    yoy = item.yoy.toDecimalOrNull(),
                    mom = item.mom.toDecimalOrNull(),
                    singleYoy = item.singleYoY.toDecimalOrNull()
                )
            }.distinctBy { it.reportDate to it.metricName }

            save("关键指标", raw.size, rows, financialIndicatorMapper::upsertBatch, start)
        }
    }

    /**
     * 同步历史分红（三方 /get-share-out-bonus）。
     *
     * 不做「只保留实施方案」的过滤：方案进度本身是有用的信息（能看出取消分红、还停在预案），
     * 过滤交给查询侧，落库层保持与上游一致。
     */
    fun syncShareOutBonus(symbol: String): SyncResult {
        val requestCode = requireCode(symbol)
        ensureNotFullSyncing(requestCode)
        return guarded(bonusSyncing, "分红数据同步") {
            val start = System.currentTimeMillis()

            val data = akshareClient.getShareOutBonus(requestCode)
            val code = data.symbol.trim().ifEmpty { requestCode }
            val raw = data.items ?: emptyList()

            val rows = raw.mapNotNull { item ->
                // report_period 是幂等键的一部分，空值行直接跳过（三方正常情况下不会给空）
                val reportPeriod = item.reportPeriod.nullIfPlaceholder() ?: return@mapNotNull null
                StockShareOutBonusEntity(
                    code = code,
                    reportPeriod = reportPeriod,
                    boardDate = item.boardDate.toLocalDateOrNull(),
                    shareholderMeetingNoticeDate = item.shareholderMeetingNoticeDate.toLocalDateOrNull(),
                    implementationNoticeDate = item.implementationNoticeDate.toLocalDateOrNull(),
                    bonusPlan = item.bonusPlan.nullIfPlaceholder(),
                    aShareRecordDate = item.aShareRecordDate.toLocalDateOrNull(),
                    aShareExDividendDate = item.aShareExDividendDate.toLocalDateOrNull(),
                    totalBonus = item.totalBonus.nullIfPlaceholder(),
                    planProgress = item.planProgress.nullIfPlaceholder(),
                    dividendPayoutRatio = item.dividendPayoutRatio.nullIfPlaceholder(),
                    preTaxDividendYield = item.preTaxDividendYield.nullIfPlaceholder()
                )
            }.distinctBy { it.reportPeriod }

            save("分红数据", raw.size, rows, shareOutBonusMapper::upsertBatch, start)
        }
    }

    /**
     * 互斥执行：同一任务正在跑时直接 409，不做排队。
     * 排队没有意义 —— 上游本来就是全量快照，后一次跑完会把前一次的结果覆盖成一样的。
     */
    private fun <T> guarded(flag: AtomicBoolean, label: String, action: () -> T): T {
        if (!flag.compareAndSet(false, true)) {
            throw BizException.conflict("${label}正在执行中，请稍后再试")
        }
        try {
            return action()
        } finally {
            flag.set(false)
        }
    }

    /**
     * 全量同步进行中的同 code 单任务调用：不执行，直接返回可读提示。
     *
     * 检查放在 [guarded] 之前，有两个原因：
     * 1. 被拒的调用不该顺手占住全局互斥标记——否则一次注定被拒的请求会让真正想跑的其他
     *    股票也多等一轮（标记是按任务全局的，不是按 code）。
     * 2. 提示语要说清「是谁在占着」：这里能确定是「全量同步」，比笼统的「股东户数同步
     *    正在执行中」有用得多。
     *
     * **编排层自己发起的调用要放行**：StockFullSyncService 内部就是依次调这四个方法，
     * 若不放行，全量同步每次都会三块全 FAILED。放行条件收得很紧——必须是同一个线程、
     * 同一个 code（见 StockFullSyncGuard.isCurrentThreadOwner），别的 HTTP 线程照样被挡。
     */
    private fun ensureNotFullSyncing(code: String) {
        if (fullSyncGuard.isFullSyncing(code) && !fullSyncGuard.isCurrentThreadOwner(code)) {
            throw BizException.conflict(
                "股票 $code 正在执行全量同步，本次单任务同步未执行，请等全量同步结束后再试"
            )
        }
    }

    /**
     * 分批落库 + 统计。
     *
     * 分批是为了控制单条 SQL 的体积：500 行 × 15 列大约 30KB，
     * 远低于 MySQL 默认 max_allowed_packet（4MB），也避免长事务式的锁等待。
     */
    private fun <T> save(
        label: String,
        rawCount: Int,
        rows: List<T>,
        upsert: (List<T>) -> Int,
        start: Long
    ): SyncResult {
        if (rows.isEmpty()) {
            log.warn("{} 无可落库数据 raw={}，跳过写库", label, rawCount)
            return SyncResult(
                total = rawCount,
                saved = 0,
                skipped = rawCount,
                batches = 0,
                costMs = System.currentTimeMillis() - start
            )
        }

        val batches = rows.chunked(UPSERT_BATCH_SIZE)
        var affected = 0
        batches.forEachIndexed { idx, batch ->
            affected += upsert(batch)
            log.info("{} 落库批次 {}/{} size={}", label, idx + 1, batches.size, batch.size)
        }

        val cost = System.currentTimeMillis() - start
        // affected 不能当「写入条数」用：MySQL 对 ON DUPLICATE KEY UPDATE 的计数是
        // 新增 1 / 更新 2 / 未变 0，只适合放日志。
        log.info(
            "{} 落库完成 raw={} saved={} skipped={} batches={} affected={} cost={}ms",
            label, rawCount, rows.size, rawCount - rows.size, batches.size, affected, cost
        )
        return SyncResult(
            total = rawCount,
            saved = rows.size,
            skipped = rawCount - rows.size,
            batches = batches.size,
            costMs = cost
        )
    }

    /**
     * 入参代码归一化。
     *
     * 只做「取出 6 位数字」这一件事，和 Python 侧 normalize_symbol 的口径一致：
     * 600519 / sh600519 / 600519.SH 都能过，明显不是股票代码的直接 400，
     * 不把明显非法的请求打到上游去（一次上游调用等于一次真实爬虫请求，成本不低）。
     */
    private fun requireCode(symbol: String): String =
        CODE_PATTERN.matcher(symbol).let { matcher ->
            if (matcher.find()) matcher.group() else
                throw BizException.badRequest("股票代码格式不正确，请传入 6 位数字代码，例如 600519")
        }

    private companion object {
        /** 单批写入条数，配合 JDBC 的 rewriteBatchedStatements=true 生效 */
        const val UPSERT_BATCH_SIZE = 500

        /** 三方支持的三档复权；空字符串表示不复权 */
        val ADJUST_VALUES = setOf("", "qfq", "hfq")

        val ISO_DATE: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

        val CODE_PATTERN: Pattern = Pattern.compile("\\d{6}")
    }
}
