package com.example.StocktKtService.service.reptilecallv2

import com.example.StocktKtService.common.config.BatchExecutorConfig
import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecallv2.IndicatorFullSyncSnapshot
import com.example.StocktKtService.model.reptilecallv2.IndicatorPeriodFailure
import com.example.StocktKtService.model.reptilecallv2.SyncLedgerTaskType
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockFinancialIndicatorMapper
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockSyncLedgerMapper
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import org.springframework.stereotype.Service
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 关键指标(v2)的**全量逐期同步**：给定日期区间 → 展开成报告期列表 → 一期一期拉、一期一期落库。
 *
 * 七个刻意的设计：
 *
 * 1. **按报告期循环，不用区间查询一次拉完**。tushare `fina_indicator_vip` 单次上限 12000 行，
 *    单期全市场约 5600 行、三期就触顶并静默截断。所以「一次请求覆盖 2015 至今」在物理上不成立，
 *    必须拆成 47 次单期请求 —— 这不是取舍，是唯一可行的做法。
 *
 * 2. **报告期只能是季度末**（03-31 / 06-30 / 09-30 / 12-31），不能「每三个月往后数」。
 *    从区间起点算出「>= start 的第一个季度末」，再走到「<= end 的最后一个季度末」。
 *    end 会被收敛到今天之前：否则会生成 2026-12-31 这种还没到的期，白打一次上游空请求。
 *
 * 3. **异步执行，启动接口立即返回**。47 期按实测 20~25 秒/期（单期报文约 16MB）估要 15~20 分钟，
 *    跑在请求线程里必被网关掐断，掐断后调用方拿不到结果、却不知道服务端已经写了一半。
 *    这里 submit 到独立线程池后立刻返回快照，进度靠 status 轮询。
 *
 * 4. **单期失败不中断整轮**。第 8 期超时就把后面 39 期全废掉的代价太大；
 *    失败期进 failedList，整轮结束后用单期接口 /sync-stock-indicator?period=xxx 补即可。
 *    与 v1 全量同步「部分成功是正常结果」同一口径。
 *
 * 5. **停止是协作式的，不杀线程**。stop 只置标志，当前这一期（可能正在 HTTP 请求）跑完才退出。
 *    不用 Thread.interrupt()：RestTemplate 阻塞读不一定响应中断，强杀更容易漏掉连接释放。
 *    最坏多等一期（读超时 20s 上限），这点延迟换「状态一定与实际一致」是划算的。
 *
 * 6. **不跳过库里已有的期**。财报会追溯调整（同一 2013 年报几年后被重述），
 *    重跑覆盖才是正确行为；跳过只能省几分钟，却会在库里留下永久失真的老数据。
 *    幂等 upsert 让「重复覆盖」本身没有副作用。
 *
 * 7. **锁由本类持有、单期接口复用**。整轮开始前从 StockIndicatorSyncService 抢一次锁，
 *    整轮结束才放；期间任何单期请求都会 409。但每期调用的是无锁的 doSyncPeriod，
 *    否则全量循环会把自己 409 掉（和 v1 StockFullSyncGuard.runAsOwner 是同一个思路）。
 *
 * 没有持久化：这一轮跑到第几期只存在内存里。进程重启后需要重新 start，
 * 已写入的期幂等覆盖，不会产生脏数据 —— 这比维护一张「批次进度表」简单得多，
 * 而且这份快照本来就是可观测性而不是业务数据。
 */
@Service("stockIndicatorFullSyncServiceV2")
class StockIndicatorFullSyncService(
    private val indicatorSyncService: StockIndicatorSyncService,
    private val indicatorMapper: StockFinancialIndicatorMapper,
    private val ledger: SyncLedgerService,
    private val ledgerMapper: StockSyncLedgerMapper,
    @Qualifier(BatchExecutorConfig.STOCK_INDICATOR_EXECUTOR)
    private val executor: ThreadPoolTaskExecutor
) {

    private val log = logger()

    /** 只保护 start / stop / 收尾发布之间的状态切换，内部没有 IO */
    private val lifecycleLock = Any()

    /** 是否有整轮在执行。唯一权威来源，快照的 state 由它推导 */
    private val running = AtomicBoolean(false)

    /**
     * 停止请求标志。
     *
     * 必须 @Volatile：HTTP 线程写、跑批线程在循环里读，缺了它 JIT 可能把读优化成寄存器缓存，
     * 表现为「点了停止永远不停」。
     */
    @Volatile
    private var stopRequested = false

    @Volatile
    private var currentPeriod: String? = null

    @Volatile
    private var windowStart: String? = null

    @Volatile
    private var windowEnd: String? = null

    @Volatile
    private var totalPeriods = 0

    /** 本轮是怎么定出窗口的：FULL=日期区间 / PERIOD=指定单期 / AUTO=账本水位自动算 */
    @Volatile
    private var runMode: String? = null

    /** 本轮里「无条件重刷」的期数（最近 N 期，披露期内数据仍在增长，必须重扫） */
    @Volatile
    private var basePeriods = 0

    /** 本轮里「因为缺口而补跑」的期数 = totalPeriods - basePeriods（负数时按 0 展示） */
    @Volatile
    private var gapPeriods = 0

    /**
     * 账本 + 库内数据共同确认「已覆盖到」的最新一期。
     *
     * 它是这次窗口「从哪儿开始补」的依据，也是排查「为什么跑了 6 期」最直观的线索：
     * watermark 之后到锚点之间的期，就是本次要跑的期。
     */
    @Volatile
    private var watermarkPeriod: String? = null

    /**
     * 本轮的批次 id，形如 `INDICATOR-20261209-171230-A3F9`。
     *
     * 下传给每一期，写进 stock_sync_ledger_v2 —— 这样「这一轮哪几期失败了」
     * 用一条 SQL 就能查出来（`WHERE batch_id = ? AND status = 'FAILED'`），
     * 不必翻日志、也不受内存快照被下一次 start 清空的影响。
     */
    @Volatile
    private var currentBatchId: String? = null

    @Volatile
    private var startedAt: LocalDateTime? = null

    @Volatile
    private var finishedAt: LocalDateTime? = null

    /** 本轮开始的毫秒时刻（算耗时用）；结束后仍保留，用于 status 回看总耗时 */
    @Volatile
    private var runStartedAtMs = 0L

    /** 上一轮的总耗时：结束后 running 为 false，此时用它与 runStartedAtMs 无关 */
    @Volatile
    private var lastElapsedMs = 0L

    @Volatile
    private var lastPeriodCostMs = 0L

    private val doneCount = AtomicInteger(0)
    private val failedCount = AtomicInteger(0)
    private val emptyCount = AtomicInteger(0)
    private val savedRows = AtomicLong(0)
    private val skippedRows = AtomicLong(0)

    /** 失败明细：跑批线程写、HTTP 线程读，用写时复制避免遍历时被改 */
    private val failures = CopyOnWriteArrayList<IndicatorPeriodFailure>()

    /**
     * 启动一轮全量逐期同步，**立即返回**。
     *
     * @param startDate 起始日期，支持 yyyy-MM-dd 或 yyyyMMdd；不传默认 2015-01-01
     * @param endDate   结束日期，同上；不传默认今天，传未来会被收敛到今天
     * @throws BizException 日期非法 / 区间内没有报告期（400）、已有同步在执行（409）、
     *                      线程池提交失败（500）
     */
    fun start(startDate: String?, endDate: String?): IndicatorFullSyncSnapshot =
        // 参数校验和报告期展开都放在锁外：非法入参不该占用 running 标志。
        // 顺带让「区间内没有报告期」这类错误在提交任务之前就暴露。
        launch(planPeriods(startDate, endDate))

    /**
     * 增量刷新：窗口由**账本水位 + 库内行数**共同算出，不用人工心算期号。
     *
     * 三种形态（同一个接口，看入参）：
     * 1. `period=20260930` —— 只跑这一期，跳过一切推算（手工补某一期用）；
     * 2. 全不传 —— 自动：最近 [DEFAULT_LOOKBACK_PERIODS] 期无条件重刷，
     *    更早的缺口一路往前补到「连续两期库里都有足量数据」为止；
     * 3. 只传 [lookbackPeriods] / [maxGapPeriods] —— 微调上面那套自动窗口。
     *
     * 锚点仍是「今天之前的最后一个季度末」，**不是**库里的 `MAX(end_date)`：
     * 前者代表「上游此刻应该有数据的最新期」，库落后恰恰是要用缺口扩展去补的场景，
     * 拿库里的值当锚点会把缺口算成 0。
     *
     * 水位判定以**库内每期行数**为准，而不是「账本上有没有 SUCCESS」：
     * - 账本说跑过、库里却是空壳（上游截断 / 落库中断），只有行数看得出来；
     * - 账本被清理过、库里数据还在（真实发生过：清完账本再跑增量），
     *   只看账本会把 47 期全判成缺口，直接 400。
     * 数据本身才是最终事实，账本只是过程记录。
     *
     * @param period          报告期 YYYYMMDD；传了就只跑这一期
     * @param lookbackPeriods 基础重刷期数，范围 2~5，不传默认 2
     * @param maxGapPeriods   自动往前补的缺口上限期数，默认 12，范围 1~40
     * @throws BizException 期号非法/非季度末/未来（400）、缺口超过上限（400）、表内无数据（400）、
     *                      已有同步在执行（409）
     */
    fun startIncremental(
        period: String?,
        lookbackPeriods: Int?,
        maxGapPeriods: Int?
    ): IndicatorFullSyncSnapshot {
        val single = period?.trim().orEmpty()
        val plan = if (single.isNotEmpty()) {
            singlePeriodPlan(single)
        } else {
            autoIncrementalPlan(lookbackPeriods, maxGapPeriods)
        }
        return launch(plan)
    }

    /**
     * 单期计划：不推算窗口，只跑这一期。
     *
     * 为什么要拦「非季度末」：tushare 对 20260915 这种日期稳定返回 0 行。
     * 放过去的话，一次必然失败的上游请求 + 一条 EMPTY 账本记录，
     * 而那条 EMPTY 会被水位算法当成「这一期扫过了」—— 白花的钱事小，污染水位事大。
     */
    private fun singlePeriodPlan(value: String): PeriodPlan {
        val text = CompactDate.require(value, "period")
            ?: throw BizException.badRequest("period 不能为空，格式 YYYYMMDD，例如 20260930")
        val date = CompactDate.toLocalDate(text)
            ?: throw BizException.badRequest("period($text) 不是合法日期，请传 YYYYMMDD，例如 20260930")
        val today = LocalDate.now()
        if (date.isAfter(today)) {
            throw BizException.badRequest("period($text) 晚于今天（$today），这一期还不可能有任何数据")
        }
        if (!isQuarterEnd(date)) {
            throw BizException.badRequest(
                "period($text) 不是季度末：A 股报告期只有 03-31 / 06-30 / 09-30 / 12-31，" +
                    "其它日期上游会稳定返回 0 行"
            )
        }
        requireBaseline()
        return PeriodPlan(date, date, listOf(text), MODE_PERIOD, basePeriods = 1)
    }

    /**
     * 自动窗口：最近 N 期必跑 + 往前补缺口。
     *
     * 缺口识别是「由近到远」扫的，遇到连续 [CONFIRM_STREAK] 期库内都有足量数据就停 ——
     * 连续两期而不是一期，是为了防「个别期被误删」：单期有数据只能说明这一期在，
     * 更老的那期可能缺，多扫一期只多花 20 秒，漏一期要用 full 补十几分钟。
     *
     * 缺口超过 [maxGapPeriods] 时直接 400 而不是截断：截断会得到一份
     * 「看着成功、其实还差一大段」的数据，这比报错难发现得多。
     */
    private fun autoIncrementalPlan(
        lookbackPeriods: Int?,
        maxGapPeriods: Int?
    ): PeriodPlan {
        val today = LocalDate.now()
        val anchor = latestQuarterEndOnOrBefore(today)
        val baseCount = normalizeLookback(lookbackPeriods)
        val gapLimit = normalizeGapLimit(maxGapPeriods)

        requireBaseline()

        // 多取一期当「哨兵」：如果连最早那一期都还是缺口，说明真实缺口比上限更大
        val candidates = lastNQuarterEnds(anchor, baseCount + gapLimit + 1)
            .filter { !it.isBefore(DEFAULT_START) }
        val baseFrom = candidates[candidates.size - baseCount]

        // 库内每期行数：这一期「真的有数据」吗
        val rowCounts = indicatorMapper.selectEndDateCounts()
            .mapNotNull { stat -> stat.endDate?.let { date -> date.format(COMPACT) to stat.rowCount } }
            .toMap()

        var from = baseFrom
        var confirmed = 0
        for (date in candidates.filter { it.isBefore(baseFrom) }.asReversed()) {
            val populated = (rowCounts[date.format(COMPACT)] ?: 0L) >= MIN_PERIOD_ROWS
            if (populated) {
                confirmed++
                if (confirmed >= CONFIRM_STREAK) break
            } else {
                // 一旦断了就重置：后面（更老）的期即便有数据，也说明中间这一段是缺的
                confirmed = 0
                from = date
            }
        }

        // 扫到哨兵还没停 = 缺口比上限更大。除非哨兵已经是能取到的最早期（2015-03-31），
        // 那种情况缺口是有限的，直接跑完即可。
        if (from == candidates.first() && from.isAfter(DEFAULT_START)) {
            throw BizException.badRequest(
                "缺口超过 $gapLimit 期（从 $anchor 一路往前数到 ${candidates.first()} 都缺数据），" +
                    "增量接口不适合补这么大的缺口；请用全量接口 " +
                    "/api/v2/reptile/sync-stock-indicator/full?startDate=yyyy-MM-dd 指定起点，" +
                    "或调大 maxGapPeriods（上限 $MAX_GAP_LIMIT）"
            )
        }

        val periods = candidates.filter { !it.isBefore(from) }.map { it.format(COMPACT) }
        val gapCount = (periods.size - baseCount).coerceAtLeast(0)
        val watermark = candidates.filter { it.isBefore(from) }.maxOrNull()?.format(COMPACT)

        log.info(
            "关键指标(v2)增量：锚点={} 基础重刷{}期 缺口{}期 共{}期 {}~{} 水位={}",
            anchor, baseCount, gapCount, periods.size, periods.first(), periods.last(), watermark ?: "-"
        )
        return PeriodPlan(
            start = from,
            end = anchor,
            periods = periods,
            mode = MODE_AUTO,
            basePeriods = baseCount,
            gapPeriods = gapCount,
            watermark = watermark
        )
    }

    /** 库空时增量毫无意义：没有「已覆盖到哪期」可参考，直接引导去全量 */
    private fun requireBaseline() {
        val dbMax = indicatorMapper.selectMaxEndDate()
        if (dbMax == null) {
            throw BizException.badRequest(
                "stock_financial_indicator_v2 还没有任何数据，无法增量；请先用全量接口 " +
                    "/api/v2/reptile/sync-stock-indicator/full 跑一次初始同步"
            )
        }
    }

    /** 季度末判定：月份能被 3 整除，且是该月最后一天 */
    private fun isQuarterEnd(date: LocalDate): Boolean =
        date.monthValue % 3 == 0 && date.dayOfMonth == date.lengthOfMonth()

    /**
     * 真正的启动逻辑：入参已经展开成 [PeriodPlan]，这里只负责抢锁、建批次、提交线程池。
     *
     * 抽出来是为了让「全量（给区间）」和「增量（给期数）」共用同一份编排 ——
     * 两份复制的编排一定会有一边忘了放锁或者忘了清计数。
     */
    private fun launch(plan: PeriodPlan): IndicatorFullSyncSnapshot {
        // 批次 id 在锁外生成：它只是个标识，即使随后 CAS 失败被 409 掉，
        // 浪费一个 id 也无害（账本里根本不会出现它）。
        val batchId = ledger.newBatchId(SyncLedgerTaskType.INDICATOR)

        // 返回体在锁内构造：此刻 running 已 true、计数已清零，snapshot() 必然是 RUNNING。
        // 放到锁外再 snapshot() 的话，后台线程如果极快结束，接口会返回 IDLE，
        // 与「启动成功」的语义正好相反。
        val started = synchronized(lifecycleLock) {
            if (!running.compareAndSet(false, true)) {
                throw BizException.conflict(
                    "关键指标(v2)同步正在执行中（模式 ${runMode ?: "-"}，已处理 ${doneCount.get()}/$totalPeriods 期，" +
                        "当前 ${currentPeriod ?: "-"}），请先停止或等待本次结束"
                )
            }

            // 与单期接口共用同一把锁：全量在跑时手工补一期应该 409，
            // 否则两条链路同时打上游、同时 upsert 同一批主键。
            if (!indicatorSyncService.tryAcquire()) {
                running.set(false)
                throw BizException.conflict("关键指标(v2)同步正在执行中（可能是一次单期同步），请稍后再试")
            }

            stopRequested = false
            currentPeriod = null
            currentBatchId = batchId
            windowStart = plan.start.format(COMPACT)
            windowEnd = plan.end.format(COMPACT)
            totalPeriods = plan.periods.size
            runMode = plan.mode
            basePeriods = plan.basePeriods
            gapPeriods = plan.gapPeriods
            watermarkPeriod = plan.watermark
            startedAt = LocalDateTime.now()
            finishedAt = null
            runStartedAtMs = System.currentTimeMillis()
            lastElapsedMs = 0L
            lastPeriodCostMs = 0L
            resetCounters()

            val initial = snapshot()
            try {
                executor.execute { runLoop(plan.periods, batchId) }
            } catch (e: Exception) {
                // 提交失败（队列满 / 池已关闭）必须把两把锁都还回去，
                // 否则标志永久为 true，之后每次 start 都 409，只能重启应用。
                running.set(false)
                indicatorSyncService.release()
                throw BizException.systemError("提交关键指标(v2)全量同步任务失败，请稍后重试", e)
            }
            initial
        }

        log.info(
            "关键指标(v2)同步已提交 模式={} 区间={}~{} 共{}期 基础重刷={} 缺口={} 水位={}",
            plan.mode, plan.start, plan.end, plan.periods.size,
            plan.basePeriods, plan.gapPeriods, plan.watermark ?: "-"
        )
        return started
    }

    /**
     * 请求停止：只置标志，当前这一期跑完才退出（协作式）。
     *
     * 幂等：没在跑时直接返回当前快照（IDLE + 上一轮结果），不报错 ——
     * 调用方在轮询和停止之间犹豫时多点一次不该收到 400/409。
     */
    fun stop(): IndicatorFullSyncSnapshot {
        synchronized(lifecycleLock) {
            if (!running.get()) {
                return snapshot()
            }
            stopRequested = true
            log.info("关键指标(v2)全量同步收到停止请求：当前报告期 {} 跑完即退出", currentPeriod ?: "-")
            return snapshot()
        }
    }

    /** 当前进度快照；free / stop / status 三个接口共用 */
    fun snapshot(): IndicatorFullSyncSnapshot {
        val alive = running.get()
        val elapsed = when {
            alive && runStartedAtMs > 0 -> System.currentTimeMillis() - runStartedAtMs
            !alive -> lastElapsedMs
            else -> 0L
        }
        return IndicatorFullSyncSnapshot(
            state = when {
                alive && stopRequested -> STATE_STOPPING
                alive -> STATE_RUNNING
                else -> STATE_IDLE
            },
            batchId = currentBatchId,
            startDate = windowStart,
            endDate = windowEnd,
            totalPeriods = totalPeriods,
            mode = runMode,
            basePeriods = basePeriods,
            gapPeriods = gapPeriods,
            watermarkPeriod = watermarkPeriod,
            donePeriods = doneCount.get(),
            failedPeriods = failedCount.get(),
            emptyPeriods = emptyCount.get(),
            currentPeriod = currentPeriod,
            savedRows = savedRows.get(),
            skippedRows = skippedRows.get(),
            lastPeriodCostMs = lastPeriodCostMs,
            elapsedMs = elapsed,
            startedAt = startedAt?.format(TIME_FORMAT),
            finishedAt = finishedAt?.format(TIME_FORMAT),
            stopPending = alive && stopRequested,
            failedList = failures.toList()
        )
    }

    /**
     * 跑批主体：严格串行，期与期之间留 1~3 秒随机间隔。
     *
     * 节流不是为了省资源，而是 tushare 有频次限制：47 次连打有被限流风险，
     * 被限流后单期会失败，虽然不会中断整轮但会白跑。
     */
    private fun runLoop(periods: List<String>, batchId: String) {
        var stopReason = STOP_REASON_FINISHED
        try {
            for ((index, period) in periods.withIndex()) {
                // 在每期开始之前检查，不是期中途：避免半期被打断，
                // 也保证「已开始的一期 = 一定有完整结果」。
                if (stopRequested) {
                    stopReason = STOP_REASON_STOPPED
                    break
                }
                currentPeriod = period
                val periodStartMs = System.currentTimeMillis()
                try {
                    // 每期一条账本：内部已负责 502 重试一次与 SUCCESS/EMPTY/FAILED 判定，
                    // 这里只管累计计数 —— 失败明细从此有了库里的版本，不再依赖内存。
                    val result = indicatorSyncService.doSyncPeriod(period, batchId)
                    savedRows.addAndGet(result.saved.toLong())
                    skippedRows.addAndGet(result.skipped.toLong())
                    if (result.saved == 0) {
                        // 空数据不是失败：新披露季的前几期、或尚未披露的未来期都会这样。
                        // 但要单独计数，否则「跑完了 47 期、入库 0 行」看不出是哪种情况。
                        emptyCount.incrementAndGet()
                        log.warn("关键指标(v2)全量：报告期 {} 上游返回 0 行可入库数据（可能尚未披露）", period)
                    }
                } catch (e: Exception) {
                    failedCount.incrementAndGet()
                    failures.add(IndicatorPeriodFailure(period, briefMessage(e)))
                    log.warn("关键指标(v2)全量：报告期 {} 同步失败，继续下一期", period, e)
                } finally {
                    doneCount.incrementAndGet()
                    lastPeriodCostMs = System.currentTimeMillis() - periodStartMs
                }
                if (index < periods.lastIndex) {
                    sleepBeforeNextPeriod()
                }
            }
        } catch (e: Exception) {
            // 走到这里说明是循环本身出错（thread.sleep 被中断之外的意外），
            // 单期异常上面已经各自吞掉了。
            stopReason = STOP_REASON_FAILED
            log.error("关键指标(v2)全量同步异常终止", e)
        } finally {
            finish(stopReason)
        }
    }

    /** 收尾：放锁、定格耗时。计数与失败明细**不清零**，留给 status 回看上一轮结果 */
    private fun finish(stopReason: String) {
        val elapsed = System.currentTimeMillis() - runStartedAtMs
        synchronized(lifecycleLock) {
            running.set(false)
            indicatorSyncService.release()
            currentPeriod = null
            stopRequested = false
            finishedAt = LocalDateTime.now()
            lastElapsedMs = elapsed
        }
        log.info(
            "关键指标(v2)全量同步结束 reason={} 区间={}~{} 处理={}/{} 失败={} 空数据={} 入库={} 跳过={} 耗时={}ms",
            stopReason, windowStart, windowEnd,
            doneCount.get(), totalPeriods, failedCount.get(), emptyCount.get(),
            savedRows.get(), skippedRows.get(), elapsed
        )
        // 失败期号单独打一行 ERROR：这是一个「可以直接复制去补数」的清单，
        // 混在上面的 summary 里会被日志检索漏掉（summary 只给出失败个数）。
        if (failures.isNotEmpty()) {
            log.error(
                "关键指标(v2)全量同步失败期号 批次={} 共{}期：{}；逐个补：/api/v2/reptile/sync-stock-indicator?period=xxx",
                currentBatchId, failures.size, failures.joinToString(",") { it.period }
            )
        }
    }

    /** 期与期之间等 1~3 秒；按 200ms 切片，停止请求最坏 200ms 内被响应 */
    private fun sleepBeforeNextPeriod() {
        var remaining = ThreadLocalRandom.current().nextLong(PERIOD_GAP_MIN_MS, PERIOD_GAP_MAX_MS + 1)
        while (remaining > 0) {
            if (stopRequested) return
            val slice = minOf(remaining, STOP_CHECK_SLICE_MS)
            try {
                Thread.sleep(slice)
            } catch (e: InterruptedException) {
                // 恢复中断标记并当作停止请求处理，让循环走正常的收尾路径
                Thread.currentThread().interrupt()
                stopRequested = true
                return
            }
            remaining -= slice
        }
    }

    /**
     * 区间 + 展开后的报告期列表 + 本轮窗口的来源信息。
     *
     * 后几个字段只用于快照展示（「这一轮为什么跑了 6 期」），不参与执行逻辑 ——
     * 把它们挂在 plan 上而不是做成可变字段，是为了让 launch 只有一处写快照来源。
     */
    private data class PeriodPlan(
        val start: LocalDate,
        val end: LocalDate,
        val periods: List<String>,
        val mode: String = MODE_FULL,
        val basePeriods: Int = 0,
        val gapPeriods: Int = 0,
        val watermark: String? = null
    )

    /**
     * 把用户给的日期区间展开成报告期列表（YYYYMMDD 字符串，升序）。
     *
     * 只认季度末：A 股报告期就是 03-31 / 06-30 / 09-30 / 12-31，
     * 传 2015-01-15 表示「从这一天起」，实际第一个报告期是 2015-03-31。
     */
    private fun planPeriods(startDate: String?, endDate: String?): PeriodPlan {
        val today = LocalDate.now()
        val start = parseDate(startDate, "startDate") ?: DEFAULT_START
        val requestedEnd = parseDate(endDate, "endDate") ?: today

        if (start.isAfter(today)) {
            throw BizException.badRequest("startDate 不能晚于今天（$today），格式 yyyy-MM-dd 或 yyyyMMdd")
        }
        if (start.isAfter(requestedEnd)) {
            throw BizException.badRequest("startDate($start) 不能晚于 endDate($requestedEnd)")
        }
        // 收敛到今天之前：未来季度的报告期必然没有数据，打上去只会得到 0 行 + 一次无谓的上游请求
        val end = if (requestedEnd.isAfter(today)) today else requestedEnd

        val quarterEnds = quarterEndsBetween(start, end)
        if (quarterEnds.isEmpty()) {
            // 典型场景：startDate=2026-10-01、endDate=今天（2026-12-09），区间内一个季度末都没有。
            // 此时不能「空跑成功」，否则调用方以为同步过了。
            throw BizException.badRequest(
                "区间 $start ~ $end 内没有报告期；A 股报告期只有季度末（03-31 / 06-30 / 09-30 / 12-31），" +
                    "请把区间放宽到至少包含一个季度末"
            )
        }
        return PeriodPlan(start, end, quarterEnds.map { it.format(COMPACT) })
    }

    /** [start, end] 内的季度末，升序 */
    private fun quarterEndsBetween(start: LocalDate, end: LocalDate): List<LocalDate> {
        val result = ArrayList<LocalDate>()
        var year = start.year
        var quarter = (start.monthValue - 1) / 3 // 0=Q1 … 3=Q4
        var candidate = quarterEndOf(year, quarter)
        while (!candidate.isAfter(end)) {
            if (!candidate.isBefore(start)) result.add(candidate)
            quarter++
            if (quarter > 3) {
                quarter = 0
                year++
            }
            candidate = quarterEndOf(year, quarter)
        }
        return result
    }

    /** 某年某季度的季度末；季度索引 0=Q1（3-31）… 3=Q4（12-31） */
    private fun quarterEndOf(year: Int, quarter: Int): LocalDate =
        YearMonth.of(year, quarter * 3 + 3).atEndOfMonth()

    /**
     * 「今天及以前」的最后一个季度末 —— 增量窗口的锚点。
     *
     * 不能直接用 [quarterEndOf] 算出当季再取，因为当季可能还没结束：
     * 今天 2026-12-09 落在 Q4 中间，12-31 还没到，上游不可能有这一期数据。
     * 这里往下退到第一个 <= today 的季度末，也就是 2026-09-30。
     */
    private fun latestQuarterEndOnOrBefore(date: LocalDate): LocalDate {
        var year = date.year
        var quarter = (date.monthValue - 1) / 3
        var candidate = quarterEndOf(year, quarter)
        while (candidate.isAfter(date)) {
            quarter--
            if (quarter < 0) {
                quarter = 3
                year--
            }
            candidate = quarterEndOf(year, quarter)
        }
        return candidate
    }

    /**
     * 以 [anchor]（必须是季度末）为终点，往前取 [count] 个季度末，**升序**返回。
     *
     * 返回升序而不是「新的在前」，是为了和 [runLoop] 的推进方向保持一致：
     * 循环从窗口最老的一期开始往后跑，中途被 stop 或失败中断时，
     * 已落库的永远是「较早的那一段」，与 full 接口「从 startDate 往后推进」的语义相同。
     */
    private fun lastNQuarterEnds(anchor: LocalDate, count: Int): List<LocalDate> {
        val result = ArrayList<LocalDate>(count)
        var year = anchor.year
        var quarter = (anchor.monthValue - 1) / 3
        repeat(count) {
            result.add(quarterEndOf(year, quarter))
            quarter--
            if (quarter < 0) {
                quarter = 3
                year--
            }
        }
        // repeat 内是从新到旧追加，这里翻回升序
        return result.asReversed()
    }

    /** 两个季度末之间隔了几期：2025-09-30 → 2026-09-30 得 4 */
    private fun quartersBetween(from: LocalDate, to: LocalDate): Int {
        val months = (to.year * 12 + to.monthValue) - (from.year * 12 + from.monthValue)
        return months / 3
    }

    /**
     * 增量期数入参：不传默认 [DEFAULT_LOOKBACK_PERIODS]；传了必须落在 [MIN_LOOKBACK]~[MAX_LOOKBACK]。
     *
     * 上限定 5 不是随意取的：单期 20~25 秒，5 期约 2 分钟，
     * 是「日常增量」能接受的量级；再往上就该走 full 接口并接受十几分钟的耗时。
     * 下限定 2 是因为最新一期在披露期内行数仍在增长（实测 2026-09-30 到 12-08 还有新公告），
     * 只刷 1 期会漏掉上一期的补披露与追溯调整。
     */
    private fun normalizeLookback(value: Int?): Int {
        if (value == null) return DEFAULT_LOOKBACK_PERIODS
        if (value < MIN_LOOKBACK || value > MAX_LOOKBACK) {
            throw BizException.badRequest(
                "lookbackPeriods 取值范围 $MIN_LOOKBACK~$MAX_LOOKBACK（不传默认 $DEFAULT_LOOKBACK_PERIODS），当前 $value"
            )
        }
        return value
    }

    /**
     * 缺口上限：不传默认 [DEFAULT_GAP_PERIODS] 期，范围 1~[MAX_GAP_LIMIT]。
     *
     * 上限定 40 期而不是 47：真到「从 2015 补起」的量级（47 期、约 17 分钟），
     * 全量接口更合适 —— 它还能顺手把区间起点写清楚。上限只是给「差十几期」留余地。
     * 每期约 20~25 秒，12 期约 4 分钟，这是「日常增量」能接受的量级。
     */
    private fun normalizeGapLimit(value: Int?): Int {
        if (value == null) return DEFAULT_GAP_PERIODS
        if (value < MIN_GAP_LIMIT || value > MAX_GAP_LIMIT) {
            throw BizException.badRequest(
                "maxGapPeriods 取值范围 $MIN_GAP_LIMIT~$MAX_GAP_LIMIT（不传默认 $DEFAULT_GAP_PERIODS），当前 $value"
            )
        }
        return value
    }

    /**
     * 日期入参：空视为不传；同时接受 yyyy-MM-dd 和 yyyyMMdd。
     *
     * 两种格式都收，是因为 v1 的接口一律 yyyy-MM-dd，而 tushare 的 period 是 yyyyMMdd，
     * 调用方很容易两边混着传。两种都认比让用户猜对格式更省事。
     */
    private fun parseDate(value: String?, label: String): LocalDate? {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return null
        return try {
            if (text.length == 8 && text.all { it.isDigit() }) {
                LocalDate.parse(text, DateTimeFormatter.BASIC_ISO_DATE)
            } else {
                LocalDate.parse(text, DateTimeFormatter.ISO_LOCAL_DATE)
            }
        } catch (e: DateTimeParseException) {
            throw BizException.badRequest("$label 格式不正确，请传 yyyy-MM-dd（2015-01-01）或 yyyyMMdd（20150101）")
        }
    }

    private fun resetCounters() {
        doneCount.set(0)
        failedCount.set(0)
        emptyCount.set(0)
        savedRows.set(0)
        skippedRows.set(0)
        failures.clear()
    }

    /** 异常 → 一句能直接展示的失败原因，不把整段堆栈塞进响应体 */
    private fun briefMessage(e: Exception): String {
        val message = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
        return if (message.length <= MAX_ERROR_LENGTH) message else message.take(MAX_ERROR_LENGTH) + "…"
    }

    private companion object {
        val DEFAULT_START: LocalDate = LocalDate.of(2015, 1, 1)
        val COMPACT: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE
        val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        const val STATE_IDLE = "IDLE"
        const val STATE_RUNNING = "RUNNING"
        const val STATE_STOPPING = "STOPPING"

        /** 窗口来源：日期区间（full 接口） */
        const val MODE_FULL = "FULL"

        /** 窗口来源：手工指定单期 */
        const val MODE_PERIOD = "PERIOD"

        /** 窗口来源：账本水位自动推算 */
        const val MODE_AUTO = "AUTO"

        const val STOP_REASON_FINISHED = "FINISHED"
        const val STOP_REASON_STOPPED = "STOPPED"
        const val STOP_REASON_FAILED = "FAILED"

        /** 期与期的间隔（毫秒）：1~3 秒随机，叠加上游频次限制的余量 */
        const val PERIOD_GAP_MIN_MS = 1_000L
        const val PERIOD_GAP_MAX_MS = 3_000L

        /** 等待期间的停止检查粒度 */
        const val STOP_CHECK_SLICE_MS = 200L

        /** 失败原因对外文案的最大长度 */
        const val MAX_ERROR_LENGTH = 200

        /** 增量刷新默认重刷期数 */
        const val DEFAULT_LOOKBACK_PERIODS = 2

        /** 增量刷新期数下限：只刷 1 期会漏掉上一期的补披露与追溯调整 */
        const val MIN_LOOKBACK = 2

        /** 增量刷新期数上限：5 期约 2 分钟，再往上应改用 full 接口 */
        const val MAX_LOOKBACK = 5

        /** 自动补缺口：默认最多补 12 期（约 4 分钟） */
        const val DEFAULT_GAP_PERIODS = 12

        const val MIN_GAP_LIMIT = 1

        /** 自动补缺口上限：40 期，再多就该走 full 接口 */
        const val MAX_GAP_LIMIT = 40

        /**
         * 判定「这一期库里真有数据」的最低行数。
         *
         * 实测单期全市场 2015 年约 2800 行、近年约 5600 行，正常期不可能低于 1000；
         * 空壳期（上游截断 / 落库中断）会是 0 到几十行。1000 这个阈值离两头都很远。
         */
        const val MIN_PERIOD_ROWS = 1_000L

        /**
         * 缺口扫描「连续几期已覆盖」才停。
         *
         * 连续两期而不是一期：单期有数据只能证明这一期在，更老的那期可能被误删。
         * 多扫一期只多花 20 秒，漏一期要用 full 补十几分钟。
         */
        const val CONFIRM_STREAK = 2
    }
}
