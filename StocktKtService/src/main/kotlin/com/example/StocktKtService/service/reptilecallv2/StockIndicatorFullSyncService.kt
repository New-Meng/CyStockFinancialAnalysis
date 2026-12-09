package com.example.StocktKtService.service.reptilecallv2

import com.example.StocktKtService.common.config.BatchExecutorConfig
import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecallv2.IndicatorFullSyncSnapshot
import com.example.StocktKtService.model.reptilecallv2.IndicatorPeriodFailure
import com.example.StocktKtService.model.reptilecallv2.SyncLedgerTaskType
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
    private val ledger: SyncLedgerService,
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
    fun start(startDate: String?, endDate: String?): IndicatorFullSyncSnapshot {
        // 参数校验和报告期展开都放在锁外：非法入参不该占用 running 标志。
        // 顺带让「区间内没有报告期」这类错误在提交任务之前就暴露。
        val plan = planPeriods(startDate, endDate)

        // 批次 id 在锁外生成：它只是个标识，即使随后 CAS 失败被 409 掉，
        // 浪费一个 id 也无害（账本里根本不会出现它）。
        val batchId = ledger.newBatchId(SyncLedgerTaskType.INDICATOR)

        // 返回体在锁内构造：此刻 running 已 true、计数已清零，snapshot() 必然是 RUNNING。
        // 放到锁外再 snapshot() 的话，后台线程如果极快结束，接口会返回 IDLE，
        // 与「启动成功」的语义正好相反。
        val started = synchronized(lifecycleLock) {
            if (!running.compareAndSet(false, true)) {
                throw BizException.conflict(
                    "关键指标(v2)全量同步正在执行中（已处理 ${doneCount.get()}/$totalPeriods 期，" +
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
            "关键指标(v2)全量同步已提交 区间={}~{} 共{}期",
            plan.start, plan.end, plan.periods.size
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

    /** 区间 + 展开后的报告期列表 */
    private data class PeriodPlan(val start: LocalDate, val end: LocalDate, val periods: List<String>)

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
    }
}
