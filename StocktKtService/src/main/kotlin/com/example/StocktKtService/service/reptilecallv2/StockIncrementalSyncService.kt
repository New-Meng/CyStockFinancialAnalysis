package com.example.StocktKtService.service.reptilecallv2

import com.example.StocktKtService.common.config.BatchExecutorConfig
import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecallv2.StockIncrementalFailure
import com.example.StocktKtService.model.reptilecallv2.StockIncrementalSnapshot
import com.example.StocktKtService.model.reptilecallv2.SyncLedgerStatus
import com.example.StocktKtService.model.reptilecallv2.SyncLedgerTaskType
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockSyncLedgerMapper
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import org.springframework.stereotype.Service
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.TreeMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * v2 **增量同步**：按**公告日**从上游补最近的股东户数 / 分红送股，不循环股票名单。
 *
 * 与 [StockAllSyncService]（合计同步）的分工：
 * - 合计同步：遍历 `stock_code_name_v2` 全表逐股拉，11166 个单元、约 1.5 小时。**只适合首次建库**；
 * - 增量同步：按公告日拉全市场，一天最多 3 次请求、秒级。**日常用它**。
 *
 * 实测依据（决定方案可行性的三条）：
 * 1. 股东户数支持公告日精确查询：`ann_date=20261209` → 73 行（单日全市场）；
 * 2. 分红支持 `ann_date` 与 `imp_ann_date` 精确查询：`ann_date=20260815` → 267 行（同日四个进度都返回）；
 * 3. 分红是**就地改写**的：同一 `(ts_code, end_date, div_proc)` 从「预案」推进到「实施」时，
 *    `ann_date` 仍停在预案日，只有 `imp_ann_date` 变成实施公告日。所以必须**两条通道各自扫**，
 *    只扫 `ann_date` 会永久漏掉所有实施数据。
 *
 * 六个刻意的设计：
 *
 * 1. **最近 `lookbackDays` 天总是重扫，不看账本**。看起来浪费（默认 7 天 × 3 = 21 次请求），
 *    但换来「当天盘后又发了新公告，下午再跑一次也能抓到」。若改成「只跑没成功过的天」，
 *    今天早上跑成功过、下午的新公告就要等到明天 —— 而明天的窗口是从明天往前算的，
 *    今天会被「连续成功」判定跳过，直接永久漏数。这个坑比 21 次请求贵得多。
 *
 * 2. **超出基础窗口后自适应补齐**。断了 10 天时，最近 7 天之外还差 3 天：算法继续往前找，
 *    直到「连续 [DONE_STREAK_STOP] 天账本都是成功/空」才认为缺口已补齐。
 *    所以「差几期」不需要传更大的参数，水位差多少就补多少，天花板是 [MAX_LOOKBACK_DAYS] 天。
 *
 * 3. **必须已有基线**。库是空的时候跑增量只能得到最近几天的碎片数据，看起来「同步成功」，
 *    实际全是窟窿。所以先查账本该维度有没有成功过，没有就 400 让调用方先跑全量 ——
 *    宁可拒绝，也不给一份假的完整性。
 *
 * 4. **刻意不提供「停止」**。增量一轮最多 3 次请求 / 通常 3~30 秒，正常情况下没人需要中断它；
 *    真要中止，重启服务比「置标志等当前单元跑完」更干脆。而少掉停止逻辑就少掉一整套
 *    STOPPING 中间态、标志位可见性、以及「停在两个维度之间」这类边界，代码只剩 RUNNING / IDLE。
 *    中断的代价也是零：账本按「天 × 维度」记账，重启后再调一次，已 SUCCESS/EMPTY 的天自动跳过。
 *
 * 5. **按「天 × 维度」记账**，`task_key` 就是 yyyyMMdd。水位判定、断点续跑、事后审计
 *    （`/sync-ledger?taskType=SHARE_OUT_BONUS_IMP`）全部复用现有账本，不需要再维护一张水位表。
 *    定长 8 位日期的字典序就是时间序，SQL 里能直接 BETWEEN。
 *
 * 6. **失败不中断整轮**。某天某维度失败（典型是 tushare 限流）只记一笔，继续跑后面的日期；
 *    再调一次就会重跑失败的天 —— 因为账本里它仍是 FAILED，不会被「已成功」跳过。
 */
@Service("stockIncrementalSyncServiceV2")
class StockIncrementalSyncService(
    private val shareholderTotalSyncService: ShareholderTotalSyncService,
    private val shareOutBonusSyncService: ShareOutBonusSyncService,
    private val ledgerMapper: StockSyncLedgerMapper,
    private val ledger: SyncLedgerService,
    @Qualifier(BatchExecutorConfig.STOCK_INCREMENTAL_EXECUTOR)
    private val executor: ThreadPoolTaskExecutor
) {

    private val log = logger()

    /** 只保护 start / finish 之间的状态切换，内部没有 IO */
    private val lifecycleLock = Any()

    /** 是否有增量任务在执行；快照的 state 由它推导，也用它做并发互斥（409） */
    private val running = AtomicBoolean(false)

    @Volatile
    private var currentBatchId: String? = null

    @Volatile
    private var currentLogicalTypes: List<String> = emptyList()

    @Volatile
    private var plannedDimensions = 0

    @Volatile
    private var currentLookbackDays = 0

    @Volatile
    private var currentWindowStart: LocalDate? = null

    @Volatile
    private var currentWindowEnd: LocalDate? = null

    @Volatile
    private var currentDate: String? = null

    @Volatile
    private var currentTaskType: String? = null

    @Volatile
    private var plannedDates = 0

    @Volatile
    private var plannedExtraDays = 0

    @Volatile
    private var totalUnits = 0

    @Volatile
    private var startedAt: LocalDateTime? = null

    @Volatile
    private var finishedAt: LocalDateTime? = null

    @Volatile
    private var runStartedAtMs = 0L

    @Volatile
    private var lastElapsedMs = 0L

    private val doneUnits = AtomicInteger(0)
    private val failedUnits = AtomicInteger(0)
    private val emptyUnits = AtomicInteger(0)
    private val truncatedHits = AtomicInteger(0)
    private val savedRows = AtomicLong(0)
    private val skippedRows = AtomicLong(0)

    private val failures = CopyOnWriteArrayList<StockIncrementalFailure>()

    /**
     * 启动一轮增量同步，**立即返回快照**。
     *
     * @param taskTypes        逻辑任务类型：SHAREHOLDER_TOTAL / SHARE_OUT_BONUS；不传默认两类
     * @param lookbackDays     基础回看天数（最近 N 天总是重扫），默认 7，范围 1~[MAX_LOOKBACK_DAYS]
     * @param lookbackPeriods  可选，按「季度期数」表达回看深度（1 期 ≈ 92 天），与 lookbackDays 取较大者
     * @param batchId          批次 id，仅用于审计；增量续跑不依赖它（跳过逻辑靠账本自动判定）
     * @throws BizException    任务类型非法 / 天数越界（400）、尚无基线（400）、已有任务在执行（409）
     */
    fun start(
        taskTypes: List<String>?,
        lookbackDays: Int?,
        lookbackPeriods: Int?,
        batchId: String?
    ): StockIncrementalSnapshot {
        val dims = resolveDimensions(taskTypes)
        val baseDays = resolveLookbackDays(lookbackDays, lookbackPeriods)

        // 基线检查：**每一个**维度都必须有成功过。只看「至少一个」是错的 ——
        // 同时请求两类、只有股东户数有基线时，分红两个维度在账本里一片空白，
        // buildPlan 会把它当成「365 天全缺」，一次误调就是 730 次请求、十几分钟。
        // 实测踩过：totalUnits 直接变成 743。所以这里 400，把选择权交回调用方。
        val missing = missingBaseline(dims)
        if (missing.isNotEmpty()) {
            throw BizException.badRequest(
                "「${missing.joinToString("/") { it.label }}」还没有同步基线；" +
                    "增量只能补最近的公告，缺基线会退化成从头补齐。请先跑一次全量：POST /api/v2/reptile/sync-stock-all，" +
                    "或把 taskTypes 收窄到已有基线的那一类"
            )
        }

        val today = LocalDate.now()
        val plan = buildPlan(today, baseDays, dims)
        if (plan.dates.isEmpty()) {
            throw BizException.badRequest("没有需要同步的日期，请检查 lookbackDays / lookbackPeriods")
        }

        val effectiveBatchId = batchId?.trim()?.takeIf { it.isNotEmpty() } ?: newBatchId()

        val snapshot = synchronized(lifecycleLock) {
            if (!running.compareAndSet(false, true)) {
                throw BizException.conflict(
                    "增量同步正在执行中（当前 ${currentDate ?: "-"} / ${currentTaskType ?: "-"}），" +
                        "请等待本次结束；增量不提供停止接口，一轮通常 3~30 秒"
                )
            }

            currentBatchId = effectiveBatchId
            currentLogicalTypes = dims.map { it.logical }.distinct()
            plannedDimensions = dims.size
            currentLookbackDays = baseDays
            currentWindowStart = plan.dates.first()
            currentWindowEnd = today
            currentDate = null
            currentTaskType = null
            plannedDates = plan.dates.size
            plannedExtraDays = plan.extraDays
            totalUnits = plan.totalUnits
            startedAt = LocalDateTime.now()
            finishedAt = null
            runStartedAtMs = System.currentTimeMillis()
            lastElapsedMs = 0L
            resetCounters()

            val initial = snapshot()
            try {
                executor.execute { runLoop(plan, effectiveBatchId) }
            } catch (e: Exception) {
                running.set(false)
                throw BizException.systemError("提交 v2 增量同步任务失败，请稍后重试", e)
            }
            initial
        }

        log.info(
            "v2 增量同步已提交 batch={} 维度={} 天={}（其中缺口补 {} 天）单元={} 窗口={}~{}",
            effectiveBatchId, currentLogicalTypes.joinToString(","),
            plan.dates.size, plan.extraDays, plan.totalUnits,
            plan.dates.first().format(ISO), today.format(ISO)
        )
        return snapshot
    }

    /** 当前进度快照；start / status 共用一套结构，调用方只需一套解析逻辑 */
    fun snapshot(): StockIncrementalSnapshot {
        val alive = running.get()
        val elapsed = when {
            alive && runStartedAtMs > 0 -> System.currentTimeMillis() - runStartedAtMs
            !alive -> lastElapsedMs
            else -> 0L
        }
        return StockIncrementalSnapshot(
            state = if (alive) STATE_RUNNING else STATE_IDLE,
            batchId = currentBatchId,
            taskTypes = currentLogicalTypes,
            dimensions = plannedDimensions,
            lookbackDays = currentLookbackDays,
            windowStart = currentWindowStart?.format(ISO),
            windowEnd = currentWindowEnd?.format(ISO),
            pendingDates = plannedDates,
            extraDays = plannedExtraDays,
            totalUnits = totalUnits,
            doneUnits = doneUnits.get(),
            failedUnits = failedUnits.get(),
            emptyUnits = emptyUnits.get(),
            savedRows = savedRows.get(),
            skippedRows = skippedRows.get(),
            truncatedHits = truncatedHits.get(),
            currentDate = currentDate,
            currentTaskType = currentTaskType,
            elapsedMs = elapsed,
            startedAt = startedAt?.format(TIME_FORMAT),
            finishedAt = finishedAt?.format(TIME_FORMAT),
            failures = failures.toList(),
            failuresTruncated = failedUnits.get() > failures.size
        )
    }

    /**
     * 跑批主体：外层日期（升序，从最早的缺口补起）、内层维度。
     *
     * 为什么从最早补而不是从今天往前补：万一中途出意外（进程重启、网络长断），
     * 已补的是「连续的一段早期数据」，剩余缺口仍然连续，下次一眼能看出还差哪几天；
     * 反过来从今天往前补，断掉时会留下「有最新数据、中间一段空洞」的形态，
     * 最难判断数据到底缺不缺。
     */
    private fun runLoop(plan: Plan, batchId: String) {
        var endReason = END_REASON_FINISHED
        try {
            for (day in plan.dates) {
                currentDate = day.format(COMPACT)
                for (dim in plan.dimensionsOf(day)) {
                    currentTaskType = dim.taskType.code
                    executeUnit(dim, day, batchId)
                }
            }
        } catch (e: Exception) {
            endReason = END_REASON_FAILED
            log.error("v2 增量同步异常终止", e)
        } finally {
            finish(endReason)
        }
    }

    /** 执行一个「日期 × 维度」单元；异常一律记一笔，绝不外抛 */
    private fun executeUnit(dim: Dimension, day: LocalDate, batchId: String) {
        val compact = day.format(COMPACT)
        try {
            // 记账 + 502 重试一次由 ledger.record 统一处理，这里只负责调起来并累计计数
            val result = ledger.record(dim.taskType, batchId, compact) {
                when (dim) {
                    Dimension.SHAREHOLDER_ANN -> shareholderTotalSyncService.doSyncShareholderTotal(
                        code = null,
                        reqAnnDate = compact,
                        reqEnddate = null,
                        reqStartDate = null,
                        reqEndDate = null,
                        minEndDate = null
                    )

                    Dimension.BONUS_ANN -> shareOutBonusSyncService.doSyncShareOutBonus(
                        code = null,
                        reqAnnDate = compact,
                        reqRecordDate = null,
                        reqExDate = null,
                        reqImpAnnDate = null,
                        reqDivProc = null,
                        minEndDate = null
                    )

                    Dimension.BONUS_IMP -> shareOutBonusSyncService.doSyncShareOutBonus(
                        code = null,
                        reqAnnDate = null,
                        reqRecordDate = null,
                        reqExDate = null,
                        reqImpAnnDate = compact,
                        reqDivProc = null,
                        minEndDate = null
                    )
                }
            }

            doneUnits.incrementAndGet()
            savedRows.addAndGet(result.saved.toLong())
            skippedRows.addAndGet(result.skipped.toLong())
            if (result.saved == 0) emptyUnits.incrementAndGet()
            // 触顶判定：返回条数正好等于上游单次上限，说明后面的行被截掉了
            if (result.total >= dim.upstreamCap) truncatedHits.incrementAndGet()
        } catch (e: Exception) {
            doneUnits.incrementAndGet()
            failedUnits.incrementAndGet()
            if (failures.size < StockIncrementalSnapshot.MAX_FAILURES_KEPT) {
                failures.add(StockIncrementalFailure(day.format(ISO), dim.taskType.code, briefMessage(e)))
            }
            log.warn("v2 增量同步：{} / {} 失败，继续下一天", compact, dim.taskType.code, e)
        }
    }

    /** 收尾：放锁、定格耗时；计数与失败明细不清零，留给 status 回看上一轮 */
    private fun finish(endReason: String) {
        val elapsed = System.currentTimeMillis() - runStartedAtMs
        synchronized(lifecycleLock) {
            running.set(false)
            currentDate = null
            currentTaskType = null
            finishedAt = LocalDateTime.now()
            lastElapsedMs = elapsed
        }
        log.info(
            "v2 增量同步结束 reason={} batch={} 单元={}/{}（失败={} 空={} 触顶={}）入库={} 跳过行={} 耗时={}ms",
            endReason, currentBatchId, doneUnits.get(), totalUnits,
            failedUnits.get(), emptyUnits.get(), truncatedHits.get(),
            savedRows.get(), skippedRows.get(), elapsed
        )
        if (failedUnits.get() > 0) {
            val sample = failures.take(50).joinToString(",") { "${it.bizDate}/${it.taskType}" }
            log.error(
                "v2 增量同步存在失败单元 共{}个 batch={}（再调一次即可重跑失败的天，已成功的天是幂等覆盖）；前{}个：{}",
                failedUnits.get(), currentBatchId, minOf(failures.size, 50), sample
            )
        }
        if (truncatedHits.get() > 0) {
            log.error(
                "v2 增量同步有 {} 个单元返回触及上游单次上限，对应日期的数据可能不完整 batch={}；" +
                    "该日期请改用单股接口补，或收窄日期范围",
                truncatedHits.get(), currentBatchId
            )
        }
    }

    /**
     * 计算本轮计划。
     *
     * 算法：从今天往前逐日走，**基础窗口内（最近 [baseDays] 天）无论账本是否成功都要重扫**；
     * 出了基础窗口之后，只在「账本没有成功」时纳入计划，并在连续 [DONE_STREAK_STOP] 天
     * 都已成功时停下 —— 说明再往前都已覆盖。
     *
     * 复杂度 O(天数 × 维度数)，最多 365×3 次内存判断，不构成开销。
     */
    private fun buildPlan(today: LocalDate, baseDays: Int, dims: List<Dimension>): Plan {
        val earliest = today.minusDays(MAX_LOOKBACK_DAYS - 1L)
        val baseWindowStart = today.minusDays(baseDays - 1L)

        // TreeMap 保证日期升序；每天挂一组「还没跑过的维度」
        val byDate = TreeMap<LocalDate, MutableList<Dimension>>()
        // 账本读失败时水位不可信：本轮只跑基础窗口，不在「不知道历史」的情况下去补 365 天
        var trustWatermark = true

        for (dim in dims) {
            val done = loadDoneKeys(dim, earliest, today)
            if (done == null) trustWatermark = false
            val known = done ?: emptySet()

            var cursor = today
            var streak = 0
            while (!cursor.isBefore(earliest)) {
                val isDone = known.contains(cursor.format(COMPACT))
                val inBaseWindow = !cursor.isBefore(baseWindowStart)
                if (inBaseWindow || (!isDone && trustWatermark)) {
                    byDate.getOrPut(cursor) { mutableListOf() }.add(dim)
                }
                if (isDone) streak++ else streak = 0
                if (trustWatermark && !inBaseWindow && streak >= DONE_STREAK_STOP) break
                cursor = cursor.minusDays(1)
            }
        }

        val dates = byDate.keys.toList()
        val extraDays = dates.count { it.isBefore(baseWindowStart) }
        val totalUnits = byDate.values.sumOf { it.size }
        return Plan(dates, byDate, extraDays, totalUnits)
    }

    /**
     * 某维度在 [from, to] 内已 SUCCESS/EMPTY 的日期集合。
     *
     * 返回 null 表示**读账本失败**，与「这个区间真的一天都没扫过」（返回空集合）必须区分：
     * 后者说明缺口大、该往前补；前者说明水位未知，只能保守地只跑基础窗口。
     * 把两者混成同一个返回值，一次库抖动就会让增量任务去打几百次上游。
     */
    private fun loadDoneKeys(dim: Dimension, from: LocalDate, to: LocalDate): Set<String>? {
        return try {
            ledgerMapper.selectByTypesAndKeyRange(
                taskTypes = listOf(dim.taskType.code),
                fromKey = from.format(COMPACT),
                toKey = to.format(COMPACT),
                statuses = listOf(SyncLedgerStatus.SUCCESS, SyncLedgerStatus.EMPTY)
            ).mapTo(HashSet()) { it.taskKey }
        } catch (e: Exception) {
            log.warn("v2 增量同步：读取 {} 的水位失败，本轮只跑基础回看窗口", dim.taskType.code, e)
            null
        }
    }

    /** 基线判定：这些维度里至少有一个曾经成功入库过，否则说明全量还没跑 */
    /**
     * 哪些维度还没有基线（账本该维度从未 SUCCESS 过）。
     *
     * 读账本失败按「缺基线」处理：这时放行等于在「不知道历史」的情况下去打 365 天，
     * 宁可 400 让调用方重试，也不要静默跑一轮几十分钟的任务。
     */
    private fun missingBaseline(dims: List<Dimension>): List<Dimension> =
        dims.filter { dim ->
            runCatching {
                ledger.listRecent(dim.taskType.code, SyncLedgerStatus.SUCCESS, 1).isEmpty()
            }.getOrDefault(true)
        }

    /** 逻辑任务类型 → 账本维度；分红展开成两个维度（公告日 / 实施公告日） */
    private fun resolveDimensions(raw: List<String>?): List<Dimension> {
        val requested = raw
            ?.flatMap { it.split(',') }
            ?.map { it.trim().uppercase() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?: emptyList()

        val logical = if (requested.isEmpty()) SUPPORTED_LOGICAL_TYPES else requested
        val unsupported = logical.filter { it !in SUPPORTED_LOGICAL_TYPES }
        if (unsupported.isNotEmpty()) {
            throw BizException.badRequest(
                "taskTypes 不支持 ${unsupported.joinToString(",")}；可选 $SUPPORTED_LOGICAL_TYPES" +
                    "（日线增量暂未纳入，见 /api/v2/reptile/sync-stock-price）"
            )
        }

        val dims = mutableListOf<Dimension>()
        if (LOGICAL_SHAREHOLDER in logical) dims += Dimension.SHAREHOLDER_ANN
        if (LOGICAL_BONUS in logical) {
            // 顺序固定：先公告日、再实施公告日。先让「预案」落地，实施通道随后补上推进结果
            dims += Dimension.BONUS_ANN
            dims += Dimension.BONUS_IMP
        }
        return dims
    }

    /**
     * 回看天数：`lookbackDays` 与 `lookbackPeriods × 92` 取较大者，收敛到 1~[MAX_LOOKBACK_DAYS]。
     *
     * 两个参数并存是为了对齐已有习惯：指标增量按「期数」表达，这里按「天」更自然，
     * 但用户说「差 10 期」时也能直接传期数。
     */
    private fun resolveLookbackDays(lookbackDays: Int?, lookbackPeriods: Int?): Int {
        val days = lookbackDays ?: DEFAULT_LOOKBACK_DAYS
        if (days < 1) throw BizException.badRequest("lookbackDays 必须 >= 1，当前 $days")

        val periods = lookbackPeriods ?: 0
        if (periods < 0) throw BizException.badRequest("lookbackPeriods 不能为负数，当前 $periods")

        val effective = maxOf(days, periods * DAYS_PER_PERIOD)
        if (effective > MAX_LOOKBACK_DAYS) {
            throw BizException.badRequest(
                "回看 $effective 天（≈ ${effective / DAYS_PER_PERIOD} 期）超过增量上限 ${MAX_LOOKBACK_DAYS} 天；" +
                    "这么大的缺口跑全量更划算：POST /api/v2/reptile/sync-stock-all（约 1.5 小时）"
            )
        }
        return effective
    }

    /** 批次 id：`INCREMENTAL-20261210-101500-A1B2`，前缀固定，不跟着 taskTypes 变 */
    private fun newBatchId(): String {
        val time = LocalDateTime.now().format(BATCH_TIME)
        val suffix = String.format("%04X", ThreadLocalRandom.current().nextInt(0x10000))
        return "INCREMENTAL-$time-$suffix"
    }

    private fun resetCounters() {
        doneUnits.set(0)
        failedUnits.set(0)
        emptyUnits.set(0)
        truncatedHits.set(0)
        savedRows.set(0)
        skippedRows.set(0)
        failures.clear()
    }

    /** 异常 → 一句能直接展示的原因，堆栈留在日志里 */
    private fun briefMessage(e: Exception): String {
        val message = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
        return if (message.length <= MAX_ERROR_LENGTH) message else message.take(MAX_ERROR_LENGTH) + "…"
    }

    /** 账本维度：一个「日期 × 维度」就是一个执行单元 */
    private enum class Dimension(
        val taskType: SyncLedgerTaskType,
        val logical: String,
        val label: String,
        /** 上游单次返回上限，返回条数等于它就说明可能被截断 */
        val upstreamCap: Int
    ) {
        SHAREHOLDER_ANN(SyncLedgerTaskType.SHAREHOLDER_TOTAL_ANN, LOGICAL_SHAREHOLDER, "股东户数(公告日)", 5500),
        BONUS_ANN(SyncLedgerTaskType.SHARE_OUT_BONUS_ANN, LOGICAL_BONUS, "分红送股(公告日)", 3000),
        BONUS_IMP(SyncLedgerTaskType.SHARE_OUT_BONUS_IMP, LOGICAL_BONUS, "分红送股(实施公告日)", 3000)
    }

    /** 一轮的计划：待跑日期（升序）+ 每天要跑的维度 */
    private class Plan(
        val dates: List<LocalDate>,
        private val byDate: Map<LocalDate, List<Dimension>>,
        val extraDays: Int,
        val totalUnits: Int
    ) {
        fun dimensionsOf(day: LocalDate): List<Dimension> = byDate[day] ?: emptyList()
    }

    private companion object {
        const val LOGICAL_SHAREHOLDER = "SHAREHOLDER_TOTAL"
        const val LOGICAL_BONUS = "SHARE_OUT_BONUS"

        val SUPPORTED_LOGICAL_TYPES: List<String> = listOf(LOGICAL_SHAREHOLDER, LOGICAL_BONUS)

        /** 默认只重扫最近 7 天：7 天 × 3 个维度 = 21 次请求，约 10 秒 */
        const val DEFAULT_LOOKBACK_DAYS = 7

        /**
         * 硬上限 365 天。
         *
         * 不是拍脑袋的数字：365 天 × 3 维度 = 1095 次请求，约 6~9 分钟，异步可停止；
         * 再往上（比如「差 10 个季度」= 920 天 = 2760 次请求 ≈ 25 分钟）已经比跑全量更贵，
         * 那时让调用方走全量接口才是对的，所以直接 400 提示，而不是硬跑。
         */
        const val MAX_LOOKBACK_DAYS = 365

        /** 一期约 92 天：季度换算成天数用的粗粒度系数，只用于「往上多找几期」的表达 */
        const val DAYS_PER_PERIOD = 92

        /** 出基础窗口后，连续这么多天账本都成功，就认为更早的缺口不存在了 */
        const val DONE_STREAK_STOP = 3

        val COMPACT: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE
        val ISO: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
        val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        val BATCH_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

        const val STATE_IDLE = "IDLE"
        const val STATE_RUNNING = "RUNNING"

        const val END_REASON_FINISHED = "FINISHED"
        const val END_REASON_FAILED = "FAILED"

        const val MAX_ERROR_LENGTH = 200
    }
}
