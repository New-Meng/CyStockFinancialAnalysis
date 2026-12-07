package com.example.StocktKtService.service.reptilecall

import com.example.StocktKtService.common.config.BatchExecutorConfig
import com.example.StocktKtService.common.config.StockBatchSyncProperties
import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.exception.ErrorCode
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecall.BatchState
import com.example.StocktKtService.model.reptilecall.BatchStopReason
import com.example.StocktKtService.model.reptilecall.StockBatchRunSnapshot
import com.example.StocktKtService.model.reptilecall.StockBatchSummary
import com.example.StocktKtService.model.reptilecall.StockPhaseSummary
import com.example.StocktKtService.model.reptilecall.StockSyncTaskType
import com.example.StocktKtService.mybatis.mapper.reptilecall.StockBatchCursorMapper
import com.example.StocktKtService.mybatis.mapper.reptilecall.StockCodeNameMapper
import com.example.StocktKtService.mybatis.mapper.reptilecall.StockSyncTaskMapper
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import org.springframework.stereotype.Service
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 批量同步的执行器：**一次跑全量 + 一次补失败**，两阶段跑完即结束。
 *
 * 七个刻意的设计：
 *
 * 1. **候选判据是水位线，不是位置指针**。判据是
 *    `last_success_at IS NULL OR < 本轮起点`，本轮成功的股票会被刷成「现在」，
 *    所以「谁还没跑完」这件事天然由业务数据自己表达，不需要维护位置。
 *
 *    但「本轮起点」必须持久化，否则每次 start 都变成新的起点、已成功的会重新入选
 *    （幂等、但白跑一遍）。它落在单行表 stock_sync_batch_cursor 里：
 *    - 表里有行 = 有未完成的本轮 → 续跑，沿用旧的 round_started_at；
 *    - 表里无行 = 没有进行中的轮次 → 新开一轮，写入当前时间；
 *    - 跑完（FINISHED）即删行，于是下次 start 又是「从头开始」。
 *
 *    **刻意不记「上次跑到哪只 code」当游标**：候选集按 last_success_at 升序取，
 *    而这一列在每只成功的瞬间就被刷新，排序键随之漂移；重启后重新查出来的列表
 *    顺序已经变了，按「code=X 的位置」续跑会漏跑或重跑。last_code 只写不读，
 *    纯粹给人看断点位置。
 *
 * 2. **工作量由「候选集」定义，不再由条数/时间上限定义**。候选集跑空就是 FINISHED。
 *    这解决了原来「maxCount=800，5659 只要分 7 轮、要手动点 7 次才能扫一遍」的问题。
 *
 * 3. **节奏靠间隔，不靠并发**。上游是爬虫服务，并发只会更容易被风控；
 *    间隔是线性可控的，且叠加 2~5 秒随机抖动（只加不减），避免固定节奏这个特征。
 *
 * 4. **第二阶段只重试「本轮没成功的」**，间隔在用户传入值上再加 10 秒更保守。
 *    判据是 `status IN ('FAILED','RUNNING') AND (finished_at IS NULL OR >= 本轮开始时间)`：
 *    RUNNING 必须算进去——那是「同步到一半被杀、结果不可信」的记录，只查 FAILED 会漏。
 *    第二阶段跑完不管还有没有失败都结束，不会无限重试。
 *
 * 5. **启动接口不能同步执行**。一轮可能是几个小时（5659 只 × 间隔），
 *    跑在请求线程里必被网关掐断。这里提交到独立线程池后立即返回快照。
 *
 * 6. **暂停不杀线程，只设标志**。循环在「每只开始之前」检查一次，等间隔期间
 *    也按 1 秒切片检查，收到就立即结束本轮（不会等满整个间隔）。
 *
 * 7. **生命周期用 synchronized 而不是纯 CAS**。start 要「判断空闲 + 重置 + 占位」
 *    三步原子完成；收尾发布汇总同样在锁内，否则新一轮 start 会在「释放占位」和
 *    「读计数器」之间把计数清零，汇总直接记成 0。
 *
 * 没有定时触发器：这是纯手动触发的任务（用户点一次，跑完两阶段就结束）。
 * 引入 @Scheduled 会让「手动点一次」和「凌晨自动跑一次」抢同一个 running 标志，
 * 而且「每天固定时刻触发」与「一轮可能要跑几小时」本身就是冲突的语义。
 */
@Service
class StockBatchSyncService(
    private val stockFullSyncService: StockFullSyncService,
    private val stockSyncTaskMapper: StockSyncTaskMapper,
    private val stockCodeNameMapper: StockCodeNameMapper,
    private val stockBatchCursorMapper: StockBatchCursorMapper,
    private val dbTableProbeService: DbTableProbeService,
    private val properties: StockBatchSyncProperties,
    @Qualifier(BatchExecutorConfig.STOCK_BATCH_EXECUTOR)
    private val executor: ThreadPoolTaskExecutor
) {

    private val log = logger()

    /** 只保护 start / pause / 收尾发布之间的状态切换，粒度极细（内部没有 IO） */
    private val lifecycleLock = Any()

    /** 是否有批次在执行。唯一权威来源，snapshot 的 state 由它推导 */
    private val running = AtomicBoolean(false)

    /**
     * 暂停请求标志。
     *
     * 必须 @Volatile：HTTP 线程写、跑批线程在循环里读，缺了它 JIT 可能把读优化成寄存器缓存，
     * 表现为「点了暂停永远不停」——这是真实会复现的问题，不是理论担忧。
     */
    @Volatile
    private var stopRequested = false

    @Volatile
    private var currentCode: String? = null

    @Volatile
    private var startedAt: LocalDateTime? = null

    /**
     * 本轮真正的起点（持久化在游标表里）。
     *
     * 与 [startedAt] 的区别：续跑时它早于本次启动时刻。
     * 候选查询的 since、以及「本轮已耗时」都用它，所以暂停再继续看到的是一条连续的进度，
     * 而不是「每次点一次就重新计时」。
     */
    @Volatile
    private var roundStartedAt: LocalDateTime? = null

    /** 本次启动是否为续跑（游标表里已有未完成的本轮） */
    @Volatile
    private var resumedRun = false

    /** 本次运行使用的基础间隔（秒），仅用于展示；实际等待还要叠加抖动 */
    @Volatile
    private var intervalSeconds = 0

    /** 当前阶段：1=全量，2=失败重试，0=空闲 */
    @Volatile
    private var phase = 0

    @Volatile
    private var phase1Planned = 0

    @Volatile
    private var phase2Planned = 0

    /** 第一阶段的结果；进入第二阶段后仍要保留，汇总里两个阶段都要有 */
    @Volatile
    private var phase1Result: StockPhaseSummary? = null

    @Volatile
    private var lastSummary: StockBatchSummary? = null

    /** 当前阶段的开始时刻，用于算阶段耗时 */
    @Volatile
    private var phaseStartedAtMs = 0L

    private val doneCount = AtomicInteger(0)
    private val okCount = AtomicInteger(0)
    private val failCount = AtomicInteger(0)
    private val skipCount = AtomicInteger(0)

    /**
     * 启动一轮批量同步：占用标志 → 判定续跑/新开 → 提交后台 → 立即返回 RUNNING 快照。
     *
     * 续跑规则由游标表决定（见类注释第 1 条）：
     * - 表里有行 → 沿用那行的 round_started_at，接着上次跑；
     * - 表里无行（上一轮已跑完被删除）→ 新开一轮，从全家第一只开始。
     *
     * @param intervalSeconds 每只股票之间的基础间隔（秒）；null 用配置默认值。
     *                        实际间隔 = 本值 + 随机 2~5 秒，第二阶段再加 10 秒。
     * @param restart 强制丢弃游标、从头开始。日常不需要它，
     *                用于「上一轮卡在一批永远失败的股票上，想彻底重来」这类人工干预。
     * @throws BizException 已有批次在跑（409）、入参越界（400）、
     *                      依赖表缺失（500）、股票列表未初始化（503）
     */
    fun start(intervalSeconds: Int?, restart: Boolean = false): StockBatchRunSnapshot {
        val seconds = resolveInterval(intervalSeconds)
        // 放在占位之前：缺任何一张表，候选查询或游标读写必然报错，
        // 与其让后台线程跑一半再炸，不如当场拒绝并给出「执行哪个脚本」的指引。
        ensureTablesReady()
        // 表在但一行都没有，跑批会「一次都不执行就 FINISHED」——必须当场拒绝，
        // 否则调用方看到的是一个「成功的空跑」，没法判断到底跑没跑。
        ensureUniverseReady()

        // 返回体在锁内构造：此刻 running 已置 true、计数已清零，snapshot() 必然是 RUNNING。
        // 如果放到锁外再 snapshot()，后台线程一旦极快结束，接口会返回 IDLE，
        // 与「启动成功」的语义正好相反。
        val started = synchronized(lifecycleLock) {
            if (!running.compareAndSet(false, true)) {
                // 与 syncAll 里按 code 冲突的处理风格一致：抛 409，不排队。
                // 排队意味着「点三次就跑三轮」，没人想要。
                throw BizException.conflict(
                    "批量同步正在执行中（第 $phase 阶段，已处理 ${doneCount.get()} 只，" +
                        "当前 ${currentCode ?: "-"}），请先暂停或等待本轮结束"
                )
            }

            // 游标读写失败必须让本轮直接不启动：否则 running 已置位而游标没写成，
            // 后台跑完时删不掉游标、下一轮又会「续跑」一个不存在的轮次。
            val plan = try {
                openOrResumeRound(restart)
            } catch (e: Exception) {
                running.set(false)
                throw BizException.localDbError("读写批量同步游标失败，本轮未启动，请稍后重试", e)
            }

            // 必须在这里重置：只有在锁内、且已确认上轮结束，重置才是原子的。
            stopRequested = false
            currentCode = null
            phase = PHASE_ALL
            phase1Planned = 0
            phase2Planned = 0
            phase1Result = null
            this.intervalSeconds = seconds
            startedAt = LocalDateTime.now()
            roundStartedAt = plan.startedAt
            resumedRun = plan.resumed
            phaseStartedAtMs = System.currentTimeMillis()
            resetPhaseCounters()

            val initial = snapshot()

            try {
                executor.execute { runLoop(seconds, plan.startedAt) }
            } catch (e: Exception) {
                // 提交失败（队列满 / 线程池已关闭）必须回滚占位，
                // 否则标志永久为 true，之后每次启动都 409，只能重启应用。
                running.set(false)
                startedAt = null
                roundStartedAt = null
                phase = 0
                // 刚新建的轮次还没跑就失败了：把游标删掉，否则下次会被当成「续跑」。
                // 续跑的轮次则保留——那是上一轮的进度，不能因为这次提交失败就丢掉。
                if (!plan.resumed) {
                    runCatching { stockBatchCursorMapper.deleteCursor() }
                }
                throw BizException.systemError("提交批量同步任务失败，请稍后重试", e)
            }
            initial
        }

        log.info(
            "批量同步已提交 间隔={}s（实际 {}-{}s，第二阶段再加 {}s）本轮起点={}{}",
            seconds, seconds + JITTER_MIN, seconds + JITTER_MAX, RETRY_EXTRA_SECONDS,
            roundStartedAt?.format(TIME_FORMAT), if (resumedRun) "（续跑）" else "（新开一轮）"
        )
        return started
    }

    /** 一轮的开始方式：起点时间 + 是否续跑 */
    private data class RoundPlan(
        val startedAt: LocalDateTime,
        val resumed: Boolean,
        val resumeFromCode: String?
    )

    /**
     * 决定本轮是续跑还是新开，并把决定写进游标表。
     *
     * 续跑时只做 resumed_count+1，**绝不动 round_started_at**：
     * 那一列是本轮的身份，一旦刷成「现在」，本轮已成功的股票会因为
     * `last_success_at < 新时间` 重新入选，「接着上次跑」就退化成从头跑。
     */
    private fun openOrResumeRound(restart: Boolean): RoundPlan {
        val cursor = if (restart) null else stockBatchCursorMapper.selectCursor()
        val resumeStart = cursor?.roundStartedAt

        if (resumeStart != null) {
            val bumped = stockBatchCursorMapper.bumpResumed()
            if (bumped > 0) {
                log.info(
                    "批量同步续跑 本轮起点={} 上次处理到={} 本轮累计已处理={} 只 第{}次续跑",
                    resumeStart.format(TIME_FORMAT), cursor.lastCode ?: "-",
                    cursor.handledCount, cursor.resumedCount + 1
                )
                return RoundPlan(resumeStart, true, cursor.lastCode)
            }
            // 读到之后被删（上一轮恰好在此刻收尾）。游标已不存在，只能新开一轮。
            log.warn("批量同步游标在读取后消失，本轮按新开处理")
        }

        val now = nowToSecond()
        stockBatchCursorMapper.resetCursor(now)
        if (restart) {
            log.info("批量同步按 restart=true 重置游标，本轮从全家第一只开始")
        } else if (cursor == null) {
            log.info("批量同步新开一轮 本轮起点={}（游标表为空，说明上一轮已跑完或首次启动）",
                now.format(TIME_FORMAT))
        }
        return RoundPlan(now, false, null)
    }

    /**
     * 请求暂停：只设标志，立刻返回 STOPPING，不等待、不打断正在跑的那一只。
     *
     * 幂等：空闲状态下调用直接返回 IDLE，不报错——重复点暂停不该出现红字。
     */
    fun pause(): StockBatchRunSnapshot {
        return synchronized(lifecycleLock) {
            if (!running.get()) {
                snapshot()
            } else {
                stopRequested = true
                log.info(
                    "批量同步收到暂停请求，第 {} 阶段，当前处理 code={}，本轮将在此只完成后停止",
                    phase, currentCode
                )
                snapshot()
            }
        }
    }

    /** 查当前状态。只读，不改变任何标志。 */
    fun snapshot(): StockBatchRunSnapshot {
        val isRunning = running.get()
        val state = when {
            !isRunning -> BatchState.IDLE
            stopRequested -> BatchState.STOPPING
            else -> BatchState.RUNNING
        }
        val begin = startedAt
        val roundBegin = roundStartedAt
        // 耗时按「本轮起点」算而不是「本次启动时刻」：续跑时两者相差可能是几个小时，
        // 用后者会让前端看到进度条每隔一段时间就归零一次。
        val elapsed = if (isRunning && roundBegin != null) {
            Duration.between(roundBegin, LocalDateTime.now()).toMillis()
        } else 0L

        // 计数类字段只反映当前阶段；空闲时一律给 0，完整结果看 lastSummary。
        // 否则 IDLE 时会显示上一阶段的残留数字，和 startedAt=null 自相矛盾。
        return StockBatchRunSnapshot(
            state = state.name,
            phase = if (isRunning) phase else 0,
            startedAt = begin?.format(TIME_FORMAT),
            roundStartedAt = if (isRunning) roundBegin?.format(TIME_FORMAT) else null,
            resumed = isRunning && resumedRun,
            intervalSeconds = intervalSeconds,
            plannedCount = if (isRunning) plannedOf(phase) else 0,
            done = if (isRunning) doneCount.get() else 0,
            ok = if (isRunning) okCount.get() else 0,
            fail = if (isRunning) failCount.get() else 0,
            skipped = if (isRunning) skipCount.get() else 0,
            currentCode = if (isRunning) currentCode else null,
            elapsedMs = elapsed,
            stopPending = isRunning && stopRequested,
            phase1 = phase1Result,
            lastSummary = lastSummary
        )
    }

    /**
     * 后台主循环：第一阶段全量 → 第二阶段补失败 → 结束。
     *
     * 单只失败绝不中断整批：一只股票让 5000 只的批次整体失败，是不可接受的。
     * 失败的自然会在第二阶段被捞回来。
     */
    private fun runLoop(baseInterval: Int, roundStartedAt: LocalDateTime) {
        var reason = BatchStopReason.FINISHED
        try {
            // ---------- 第一阶段：全量 ----------
            // 续跑时这一句查出来的就是「还没成功的」，已成功的被 last_success_at > since 挡掉。
            val phase1Codes = stockSyncTaskMapper.selectStalestSince(
                StockSyncTaskType.SHAREHOLDER_TOTAL.name, roundStartedAt
            )
            beginPhase(PHASE_ALL, phase1Codes.size)
            if (phase1Codes.isEmpty()) {
                // 续跑时常见：第一阶段早就跑完了，直接进第二阶段。
                // 不说清楚的话，日志里「候选=0 只」看着像取数出错。
                log.info("批量同步 第一阶段无候选（本轮已全部成功过），直接进入失败重试阶段")
            } else {
                log.info(
                    "批量同步 第一阶段开始 候选={} 只 间隔={}-{}s 预计耗时≈{}小时",
                    phase1Codes.size,
                    baseInterval + JITTER_MIN,
                    baseInterval + JITTER_MAX,
                    estimateHours(phase1Codes.size, baseInterval)
                )
            }

            val stoppedInPhase1 = runPhase(phase1Codes, baseInterval, PHASE_ALL)
            // 无论是否被中断都要记下来：汇总里第一阶段的结果不能因为中断就丢掉
            phase1Result = currentPhaseSummary()

            if (stoppedInPhase1) {
                reason = BatchStopReason.STOPPED
            } else {
                // ---------- 第二阶段：只补本轮失败的 ----------
                val retryCodes = stockSyncTaskMapper.selectRetryCodesSince(roundStartedAt)
                beginPhase(PHASE_RETRY, retryCodes.size)
                val retryInterval = baseInterval + RETRY_EXTRA_SECONDS
                log.info(
                    "批量同步 第二阶段（失败重试）开始 候选={} 只 间隔={}-{}s 预计耗时≈{}小时",
                    retryCodes.size,
                    retryInterval + JITTER_MIN,
                    retryInterval + JITTER_MAX,
                    estimateHours(retryCodes.size, retryInterval)
                )

                // 第二阶段跑完就结束：不管还有没有失败，都不再进入第三轮，
                // 避免「一直失败一直重试」把批次拖成无限循环。
                if (runPhase(retryCodes, retryInterval, PHASE_RETRY)) {
                    reason = BatchStopReason.STOPPED
                }
            }
        } catch (e: Exception) {
            reason = BatchStopReason.FAILED
            log.error("批量同步异常终止（第 {} 阶段，已处理 {} 只）", phase, doneCount.get(), e)
        } finally {
            publish(reason, roundStartedAt)
        }
    }

    /**
     * 跑一个阶段。返回 true 表示被暂停/中断，调用方应结束整轮。
     *
     * @param phaseIndex           阶段编号，只用于写游标的 phase 列
     * @param baseIntervalSeconds  本阶段的基础间隔；实际等待 = 本值 + 随机抖动
     */
    private fun runPhase(codes: List<String>, baseIntervalSeconds: Int, phaseIndex: Int): Boolean {
        for ((index, code) in codes.withIndex()) {
            // 检查点在「开始新的一只之前」：正在跑的那只不打断，
            // 它有 20s 读超时兜底，强行中断只会让账本停在 RUNNING。
            if (stopRequested) return true

            currentCode = code
            try {
                val result = stockFullSyncService.syncAll(code)
                if (result.success) {
                    okCount.incrementAndGet()
                } else {
                    failCount.incrementAndGet()
                    log.debug(
                        "批量同步部分失败 code={} 失败块={}", code,
                        result.items.filterNot { it.ok }.joinToString(",") { it.taskType }
                    )
                }
            } catch (e: BizException) {
                if (e.code == ErrorCode.CONFLICT.code) {
                    // 这只股票正被另一个请求同步（或全量同步刚被别的请求占用），不是错误，记跳过。
                    // 它没跑成，水位线没动，第二阶段/下一轮自然还会轮到它。
                    skipCount.incrementAndGet()
                    log.debug("批量同步跳过 code={}：{}", code, e.message)
                } else {
                    failCount.incrementAndGet()
                    log.warn("批量同步失败 code={}：{}", code, e.message)
                }
            } catch (e: Exception) {
                failCount.incrementAndGet()
                log.warn("批量同步异常 code={}", code, e)
            }

            val done = doneCount.incrementAndGet()
            // 每跑完一只就把断点写进游标：进程被杀时最多回退一只，
            // 而这个位置只用于「展示上次跑到哪」，真正的续跑靠 last_success_at 水位线。
            recordProgress(phaseIndex, code)
            // 每 50 只一行汇总：5000 只 × 3 块会是上万行 info，逐只打会淹掉日志
            if (done % PROGRESS_LOG_EVERY == 0) {
                log.info(
                    "批量同步 第 {} 阶段进展 {}/{} 成功={} 失败={} 跳过={} 阶段已耗时={}s",
                    phase, done, codes.size, okCount.get(), failCount.get(), skipCount.get(),
                    (System.currentTimeMillis() - phaseStartedAtMs) / 1000
                )
            }

            // 最后一只不用等：省掉一轮无意义的间隔
            if (index < codes.lastIndex && !sleepBeforeNext(baseIntervalSeconds)) {
                return true
            }
        }
        return false
    }

    /**
     * 两只股票之间的等待。返回 false 表示等待期间收到暂停/被中断，应立即结束本轮。
     *
     * 时长 = baseInterval + 随机 [JITTER_MIN, JITTER_MAX] 秒。
     * **只加不减**：如果允许减，用户传 2 秒、随机 -5 秒就变负数了，
     * 等于没停、甚至变相提高并发，与防风控的初衷相反。
     *
     * 按 1 秒切片检查暂停标志：一次 sleep 到底的话，点暂停要等满整个间隔才响应；
     * 间隔调到 60 秒时这个延迟已经很难接受了。
     */
    private fun sleepBeforeNext(baseIntervalSeconds: Int): Boolean {
        val jitter = ThreadLocalRandom.current().nextInt(JITTER_MIN, JITTER_MAX + 1)
        var remainingMs = (baseIntervalSeconds + jitter) * 1000L
        while (remainingMs > 0) {
            if (stopRequested) return false
            val slice = minOf(remainingMs, PAUSE_CHECK_SLICE_MS)
            try {
                Thread.sleep(slice)
            } catch (e: InterruptedException) {
                // 停机时线程池会中断任务：恢复中断标志，按「被停止」处理，不再继续下一次等待
                Thread.currentThread().interrupt()
                log.info("批量同步等待间隔时被中断，结束本轮")
                return false
            }
            remainingMs -= slice
        }
        return true
    }

    /** 切换阶段：重置计数，记录候选数与本阶段起点 */
    private fun beginPhase(index: Int, planned: Int) {
        phase = index
        if (index == PHASE_ALL) phase1Planned = planned else phase2Planned = planned
        phaseStartedAtMs = System.currentTimeMillis()
        resetPhaseCounters()
    }

    private fun resetPhaseCounters() {
        doneCount.set(0)
        okCount.set(0)
        failCount.set(0)
        skipCount.set(0)
    }

    private fun plannedOf(index: Int): Int = when (index) {
        PHASE_ALL -> phase1Planned
        PHASE_RETRY -> phase2Planned
        else -> 0
    }

    private fun currentPhaseSummary(): StockPhaseSummary = StockPhaseSummary(
        phase = if (phase == 0) PHASE_ALL else phase,
        planned = plannedOf(phase),
        done = doneCount.get(),
        ok = okCount.get(),
        fail = failCount.get(),
        skipped = skipCount.get(),
        elapsedMs = (System.currentTimeMillis() - phaseStartedAtMs).coerceAtLeast(0L)
    )

    /**
     * 截到秒的时间。
     *
     * 本轮起点要落库（DATETIME 无小数位），而 `LocalDateTime.now()` 带纳秒，
     * 写进 MySQL 会被**四舍五入**——结果就是库里的起点比内存里晚最多 1 秒。
     * 续跑时用的是库里那个值，于是「起点那一秒内成功的股票」会被判成
     * `last_success_at < since` 而重新入选，白跑一遍。
     * 内存与库必须是同一个值，这里主动截断。
     */
    private fun nowToSecond(): LocalDateTime = LocalDateTime.now().withNano(0)

    /**
     * 把断点写进游标表。
     *
     * 写失败**不能中断整批**：游标只是「上次跑到哪」的展示信息与轮次身份，
     * 真正的数据进度在 stock_sync_task.last_success_at 里。
     * 为了一条 UPDATE 失败而让 5000 只的批次挂掉，是本末倒置。
     */
    private fun recordProgress(phaseIndex: Int, code: String) {
        try {
            if (stockBatchCursorMapper.updateProgress(phaseIndex, code) == 0) {
                // 游标被删了（上一轮恰好收尾）。本次仍在跑，只是以后无法续跑，
                // 下一轮 start 会新开——不属于错误，降级为 warn。
                log.warn("批量同步游标已不存在，本次进度无法续跑 code={}", code)
            }
        } catch (e: Exception) {
            log.warn("批量同步游标更新失败 code={}（不影响本次同步）", code, e)
        }
    }

    /**
     * 收尾并发布汇总，然后释放占位。
     *
     * 整段必须在 lifecycleLock 内，三个原因：
     * ① 若先 running.set(false) 再读计数器，新的 start() 可能抢在这两步之间把计数清零，
     *    本轮汇总就被记成「已处理 0 只」；
     * ② 同理，startedAt 会被新一轮覆盖，写进 summary 的开始时间就串了；
     * ③ 反过来，若在这里清 startedAt 却不同锁，会把刚提交的新一轮的开始时间抹掉。
     * start() 也要拿这把锁才能置 running，所以两边天然串行。
     */
    private fun publish(reason: BatchStopReason, roundStart: LocalDateTime) {
        // 耗时按「本轮起点」算：续跑时本轮可能横跨几次启动（中间被暂停过），
        // 用本次启动时刻当起点会把之前那段时间吃掉，看起来像「跑得很快」。
        val elapsed = Duration.between(roundStart, LocalDateTime.now()).toMillis().coerceAtLeast(0L)
        val summary = synchronized(lifecycleLock) {
            val built = StockBatchSummary(
                stopReason = reason.name,
                intervalSeconds = intervalSeconds,
                // 第一阶段结果在 runLoop 里已固化；万一在取数阶段就炸了，退化成空结果
                phase1 = phase1Result ?: StockPhaseSummary(PHASE_ALL, 0, 0, 0, 0, 0, 0),
                phase2 = if (phase == PHASE_RETRY) currentPhaseSummary() else null,
                elapsedMs = elapsed,
                startedAt = roundStart.format(TIME_FORMAT),
                finishedAt = LocalDateTime.now().format(TIME_FORMAT)
            )
            lastSummary = built
            running.set(false)
            currentCode = null
            // 清掉开始时间：否则 state=IDLE 时 startedAt 还挂着上一轮的旧值，
            // 而 elapsedMs 恒为 0，两个字段自相矛盾。本轮耗时看 lastSummary.elapsedMs。
            startedAt = null
            roundStartedAt = null
            resumedRun = false
            phase = 0

            // 跑完就删游标 —— 这是「下次点 start 从头开始」的唯一实现方式。
            // 只删 FINISHED：STOPPED（用户暂停）和 FAILED（异常终止）必须留着，
            // 否则一次暂停就把本轮进度清零了。
            if (reason == BatchStopReason.FINISHED) {
                // 删不掉不能影响收尾：留着一行游标最坏的后果是下次被当成「续跑」，
                // 而那时候选集会算出来是空的/只剩失败的，不会跑错数据。
                runCatching { stockBatchCursorMapper.deleteCursor() }
                    .onFailure { log.warn("批量同步跑完但删除游标失败，下一轮会被当成续跑", it) }
            }
            built
        }
        // 日志用汇总里的值而不是再读一次计数器：锁已放开，下一轮 start 可能已经把计数清零
        log.info(
            "批量同步结束 原因={} 第一阶段 {}/{} 成功={} 失败={} 跳过={} | " +
                "第二阶段 {}/{} 成功={} 失败={} 跳过={} | 总耗时={}s",
            summary.stopReason,
            summary.phase1.done, summary.phase1.planned, summary.phase1.ok,
            summary.phase1.fail, summary.phase1.skipped,
            summary.phase2?.done ?: 0, summary.phase2?.planned ?: 0,
            summary.phase2?.ok ?: 0, summary.phase2?.fail ?: 0, summary.phase2?.skipped ?: 0,
            summary.elapsedMs / 1000
        )
    }

    /** 粗估耗时（小时），只用于启动日志，让运维一眼看出「这一轮要跑到几点」 */
    private fun estimateHours(count: Int, baseInterval: Int): String {
        if (count <= 0) return "0"
        // 平均抖动按 (2+5)/2 = 3.5 秒算，再加上单只约 1.4 秒的同步耗时
        val avgMsPerStock = (baseInterval + (JITTER_MIN + JITTER_MAX) / 2.0 + AVG_SYNC_SECONDS) * 1000
        return String.format("%.1f", count * avgMsPerStock / 3_600_000)
    }

    private fun resolveInterval(input: Int?): Int {
        val value = input ?: properties.intervalSeconds
        if (value < 1 || value > MAX_INTERVAL_SECONDS) {
            throw BizException.badRequest("intervalSeconds 必须在 1~$MAX_INTERVAL_SECONDS 之间")
        }
        return value
    }

    /**
     * 跑批依赖「应做全集」「水位线账本」「单行游标」三张表，缺任何一个都不能开跑。
     *
     * 这里不做 syncAll 那种「缺表就降级」的处理：单只同步缺表只是少了审计，
     * 批量同步缺表会退化成「每次都取到同一批股票」，无限重复爬同一批，
     * 而且从接口上看一切正常——这种静默错误必须当场拒绝。
     */
    private fun ensureTablesReady() {
        val missing = dbTableProbeService.missingTables(
            listOf(CODE_NAME_TABLE, SYNC_TASK_TABLE, BATCH_CURSOR_TABLE)
        )
        if (missing.isNotEmpty()) {
            throw BizException.systemError(
                "缺少表 ${missing.joinToString("、")}，批量同步无法按水位线取数，" +
                    "请先执行 建表sql/stock.sql（已存在的表是空操作，可整份重跑）"
            )
        }
    }

    /**
     * 股票列表是否已初始化。
     *
     * 表建好但一行都没有时，候选查询返回空列表 → 循环一次都不进 →
     * 以 FINISHED / planned=0 正常结束。从接口上看这是一次「成功的空跑」，
     * 和「跑完了 5000 只」几乎没法区分——这种静默错误必须当场拒绝。
     *
     * 用 503 而不是 400：请求本身没问题，缺的是数据前置条件；给出可执行的指引比
     * 只说「参数错误」有用。
     */
    private fun ensureUniverseReady() {
        val count = try {
            stockCodeNameMapper.countAll()
        } catch (e: Exception) {
            throw BizException.localDbError("查询股票列表条数失败，批量同步无法启动，请稍后重试", e)
        }
        if (count <= 0L) {
            throw BizException.localDbError(
                "股票列表还没有初始化（stock_code_name 为空），批量同步无从取数。" +
                    "请先调用 POST /api/v1/reptile/sync-stock-list 拉取全量股票代码，再启动批量同步"
            )
        }
    }

    private companion object {
        private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        private const val SYNC_TASK_TABLE = "stock_sync_task"
        private const val CODE_NAME_TABLE = "stock_code_name"
        private const val BATCH_CURSOR_TABLE = "stock_sync_batch_cursor"

        /** 阶段编号 */
        private const val PHASE_ALL = 1
        private const val PHASE_RETRY = 2

        /** 每处理多少只打一行汇总日志 */
        private const val PROGRESS_LOG_EVERY = 50

        /** 抖动区间（秒），只加不减 */
        private const val JITTER_MIN = 2
        private const val JITTER_MAX = 5

        /** 第二阶段在基础间隔上额外增加的秒数：重试时更保守 */
        private const val RETRY_EXTRA_SECONDS = 10

        /** 等待间隔期间检查暂停标志的粒度 */
        private const val PAUSE_CHECK_SLICE_MS = 1000L

        /** 单只同步的平均耗时（秒），仅用于日志里的耗时粗估 */
        private const val AVG_SYNC_SECONDS = 1.4

        /** 间隔硬上限（秒）：5659 只 × 600s 已接近 40 天，再大必然是误传 */
        private const val MAX_INTERVAL_SECONDS = 600
    }
}
