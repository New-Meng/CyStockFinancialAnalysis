package com.example.StocktKtService.service.reptilecallv2

import com.example.StocktKtService.common.config.BatchExecutorConfig
import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecallv2.StockAllSyncSnapshot
import com.example.StocktKtService.model.reptilecallv2.StockSyncFailure
import com.example.StocktKtService.model.reptilecallv2.SyncLedgerStatus
import com.example.StocktKtService.model.reptilecallv2.SyncLedgerTaskType
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockCodeNameMapper
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockSyncLedgerMapper
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import org.springframework.stereotype.Service
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * v2 **合计同步**：循环 `stock_code_name_v2` 全表，逐股拉股东户数 / 分红送股并落库。
 *
 * 为什么是「逐股」而不是「按期 / 按公告日拉全市场」：
 * 上游三个接口都支持 ts_code 单股维度，而一只股票的股东户数全历史实测只有 108 行、
 * 分红只有 90 行，**一次请求就能拿全**。反过来按报告期拉全市场要 47 次请求 × 每期数千行，
 * 撞 12000 行上限还得再拆 —— 那个思路只适用于「一期全市场」的指标接口，不适用于这里。
 *
 * 六个刻意的设计：
 *
 * 1. **必须异步**。实测 0.46 秒/单元（174 个单元 / 80 秒），11166 个单元 ≈ 1.5 小时、
 *    约 100 万行入库，跑在请求线程里必被网关掐断，
 *    掐断后调用方既拿不到结果，也不知道服务端写到第几只。所以 submit 后立即返回快照，
 *    进度靠 /sync-stock-all/status 轮询。
 *
 * 2. **断点续跑靠账本，不靠内存**。1.5 小时的任务中途必断（重启 / 网络 / 限流），
 *    这里没有「检查点文件」也没有「进度表」—— `stock_sync_ledger_v2` 里每个单元一行，
 *    传回同一个 batchId 就能算出哪些已经 SUCCESS/EMPTY 并跳过。账本本来就要写，
 *    拿它当检查点是零额外成本；另建一套进度机制只会出现两份互相矛盾的真相。
 *
 * 3. **单股失败不中断整轮**。某只股票 502 两次就把后面 5000 只全废掉，代价太大。
 *    失败记进账本 + 内存失败列表，继续下一只；整轮结束后按 batchId 查 FAILED 补。
 *
 * 4. **停止是协作式的**，只置标志，当前这一只（两次请求 + 落库）跑完才退出。
 *    不用 Thread.interrupt()：RestTemplate 阻塞读不一定响应中断，强杀更容易漏掉连接释放。
 *
 * 5. **2015-01-01 在本地过滤，不传给上游**。tushare 的 start_date 对股东户数指的是**公告日**，
 *    对分红**根本没有区间参数**。用参数过滤会漏掉「2015 年前报告期、2015 年后更正公告」的行，
 *    语义也对不上。所以统一策略是全拉 + 落库前按 end_date 过滤。
 *
 * 6. **不加人为间隔**。实测 174 个单元 / 80 秒 ≈ 0.46 秒/单元、约 130 次/分钟，
 *    这 174 个单元零失败，说明当前速率没撞到上游限制。刻意不加 100ms 间隔：
 *    那会把 1.5 小时拉到 1.7 小时，而收益是为一个尚未观察到的故障买保险。
 *    真撞限流会表现为成片 FAILED 并写进账本，那时传同一个 batchId 重跑即可补齐 ——
 *    这是「靠账本兜底」而不是「靠提前减速预防」。若确实需要限速，改这里的常量加 sleep 即可。
 */
@Service("stockAllSyncServiceV2")
class StockAllSyncService(
    private val codeNameMapper: StockCodeNameMapper,
    private val shareholderTotalSyncService: ShareholderTotalSyncService,
    private val shareOutBonusSyncService: ShareOutBonusSyncService,
    private val ledgerMapper: StockSyncLedgerMapper,
    private val ledger: SyncLedgerService,
    @Qualifier(BatchExecutorConfig.STOCK_ALL_EXECUTOR)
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
    private var currentBatchId: String? = null

    @Volatile
    private var currentTaskTypes: List<String> = emptyList()

    @Volatile
    private var windowStart: String? = null

    @Volatile
    private var currentTsCode: String? = null

    @Volatile
    private var currentTaskType: String? = null

    @Volatile
    private var totalStocks = 0

    @Volatile
    private var totalUnits = 0

    @Volatile
    private var startedAt: LocalDateTime? = null

    @Volatile
    private var finishedAt: LocalDateTime? = null

    /** 本轮开始的毫秒时刻；结束后仍保留，用于 status 回看总耗时 */
    @Volatile
    private var runStartedAtMs = 0L

    @Volatile
    private var lastElapsedMs = 0L

    private val doneStocks = AtomicInteger(0)
    private val doneUnits = AtomicInteger(0)
    private val resumedUnits = AtomicInteger(0)
    private val failedUnits = AtomicInteger(0)
    private val emptyUnits = AtomicInteger(0)
    private val savedRows = AtomicLong(0)
    private val skippedRows = AtomicLong(0)

    /** 失败明细：跑批线程写、HTTP 线程读，用写时复制避免遍历时被改 */
    private val failures = CopyOnWriteArrayList<StockSyncFailure>()

    /**
     * 启动一轮合计同步，**立即返回**。
     *
     * @param taskTypes 任务类型 code 列表，支持 SHAREHOLDER_TOTAL / SHARE_OUT_BONUS；
     *                  不传默认两类都跑。**不支持 PRICE_DAILY**（日线 1600 万行、约 5 小时，
     *                  单独排期，塞进来会让这个接口的耗时预期完全失真）
     * @param batchId   断点续跑用：传上一轮的 id，账本里已 SUCCESS/EMPTY 的单元直接跳过；
     *                  不传则新建一批
     * @param startDate 落库下限（报告期末 >= 此值），支持 yyyy-MM-dd 或 yyyyMMdd；默认 2015-01-01
     * @throws BizException 任务类型非法 / 名单为空 / 日期非法（400）、已有任务在执行（409）、
     *                      线程池提交失败（500）
     */
    fun start(
        taskTypes: List<String>?,
        batchId: String?,
        startDate: String?
    ): StockAllSyncSnapshot {
        // 参数校验都放在锁外：非法入参不该占用 running 标志
        val types = resolveTaskTypes(taskTypes)
        val floor = parseDate(startDate, "startDate") ?: DEFAULT_START_DATE

        // 下限晚于今天 = 所有行都会被 minEndDate 过滤掉，跑完 11166 个单元、入库 0 行，
        // 账本里全是 EMPTY，看起来「成功」实际纯属空跑。宁可在启动时 400。
        // 这个校验是实测出来的：传 startDate=2030-01-01 时真的启动了，29 个单元全 EMPTY。
        val today = LocalDate.now()
        if (floor.isAfter(today)) {
            throw BizException.badRequest(
                "startDate($floor) 不能晚于今天($today)；那样所有数据都会被过滤掉，同步等于空跑"
            )
        }

        val tsCodes = codeNameMapper.selectAllTsCodes()
        if (tsCodes.isEmpty()) {
            throw BizException.badRequest(
                "stock_code_name_v2 还没有任何股票，无法合计同步；请先调 /api/v2/reptile/sync-stock-list"
            )
        }

        val resumeBatchId = batchId?.trim()?.takeIf { it.isNotEmpty() }
        // 断点续跑：账本里这一批已经 SUCCESS / EMPTY 的单元，本轮直接跳过
        val doneKeys = if (resumeBatchId == null) emptySet() else loadDoneKeys(resumeBatchId)
        val effectiveBatchId = resumeBatchId ?: ledger.newBatchId(resolveFirstType(types))

        val started = synchronized(lifecycleLock) {
            if (!running.compareAndSet(false, true)) {
                throw BizException.conflict(
                    "合计同步正在执行中（已处理 ${doneStocks.get()}/$totalStocks 只，" +
                        "当前 ${currentTsCode ?: "-"} / ${currentTaskType ?: "-"}），请先停止或等待本次结束"
                )
            }

            stopRequested = false
            currentBatchId = effectiveBatchId
            currentTaskTypes = types.map { it.code }
            windowStart = floor.format(COMPACT)
            currentTsCode = null
            currentTaskType = null
            totalStocks = tsCodes.size
            totalUnits = tsCodes.size * types.size
            startedAt = LocalDateTime.now()
            finishedAt = null
            runStartedAtMs = System.currentTimeMillis()
            lastElapsedMs = 0L
            resetCounters()

            val initial = snapshot()
            try {
                executor.execute { runLoop(tsCodes, types, doneKeys, effectiveBatchId, floor) }
            } catch (e: Exception) {
                // 提交失败（队列满 / 池已关闭）必须把 running 还回去，
                // 否则标志永久为 true，之后每次 start 都 409，只能重启应用
                running.set(false)
                throw BizException.systemError("提交 v2 合计同步任务失败，请稍后重试", e)
            }
            initial
        }

        log.info(
            "v2 合计同步已提交 batch={} 股票={}只 类型={} 下限={} 已成功跳过={}个单元",
            effectiveBatchId, tsCodes.size, currentTaskTypes, windowStart, doneKeys.size
        )
        return started
    }

    /**
     * 请求停止：只置标志，当前这一只股票跑完才退出（协作式）。
     *
     * 幂等：没在跑时直接返回当前快照，不报错 —— 调用方在轮询和停止之间犹豫时
     * 多点一次不该收到 400/409。
     */
    fun stop(): StockAllSyncSnapshot {
        synchronized(lifecycleLock) {
            if (!running.get()) {
                return snapshot()
            }
            stopRequested = true
            log.info("v2 合计同步收到停止请求：当前 {} / {} 跑完即退出", currentTsCode ?: "-", currentTaskType ?: "-")
            return snapshot()
        }
    }

    /** 当前进度快照；start / stop / status 三个接口共用 */
    fun snapshot(): StockAllSyncSnapshot {
        val alive = running.get()
        val elapsed = when {
            alive && runStartedAtMs > 0 -> System.currentTimeMillis() - runStartedAtMs
            !alive -> lastElapsedMs
            else -> 0L
        }
        return StockAllSyncSnapshot(
            state = when {
                alive && stopRequested -> STATE_STOPPING
                alive -> STATE_RUNNING
                else -> STATE_IDLE
            },
            batchId = currentBatchId,
            taskTypes = currentTaskTypes,
            startDate = windowStart,
            totalStocks = totalStocks,
            doneStocks = doneStocks.get(),
            totalUnits = totalUnits,
            doneUnits = doneUnits.get(),
            resumedUnits = resumedUnits.get(),
            failedUnits = failedUnits.get(),
            emptyUnits = emptyUnits.get(),
            savedRows = savedRows.get(),
            skippedRows = skippedRows.get(),
            currentTsCode = currentTsCode,
            currentTaskType = currentTaskType,
            elapsedMs = elapsed,
            startedAt = startedAt?.format(TIME_FORMAT),
            finishedAt = finishedAt?.format(TIME_FORMAT),
            stopPending = alive && stopRequested,
            failures = failures.toList(),
            failuresTruncated = failedUnits.get() > failures.size
        )
    }

    /**
     * 跑批主体：外层股票、内层任务类型，严格串行。
     *
     * 顺序是「一只股票的两类都跑完，再下一只」，而不是「先把股东户数全跑完，再跑分红」：
     * 前者停了之后是一只股票的数据完整、后者停在一半会留下「所有股票都有股东户数、
     * 但都没分红」的偏态，用起来更容易踩坑（看不出是没跑完还是数据缺失）。
     */
    private fun runLoop(
        tsCodes: List<String>,
        types: List<SyncLedgerTaskType>,
        doneKeys: Set<String>,
        batchId: String,
        floor: LocalDate
    ) {
        var stopReason = STOP_REASON_FINISHED
        try {
            fromLoop@ for ((index, code) in tsCodes.withIndex()) {
                // 在每只股票开始之前检查，不是中途：避免「这只股票分红跑了一半」
                if (stopRequested) {
                    stopReason = STOP_REASON_STOPPED
                    break
                }
                currentTsCode = code

                for (type in types) {
                    if (stopRequested) {
                        stopReason = STOP_REASON_STOPPED
                        break@fromLoop
                    }
                    // 断点续跑：这一单元上一轮已经成功/为空，跳过且不计入 doneUnits
                    if (doneKeys.contains(unitKey(type, code))) {
                        resumedUnits.incrementAndGet()
                        continue
                    }
                    currentTaskType = type.code
                    executeUnit(type, code, batchId, floor)
                }

                doneStocks.incrementAndGet()
                // 每 100 只打一行，5 千多只股票时不至于刷屏，又能看出「是不是卡住了」
                if ((index + 1) % PROGRESS_LOG_EVERY == 0 || index == tsCodes.lastIndex) {
                    log.info(
                        "v2 合计同步进度 {}/{} 只（单元 {}/{} 失败={} 空={} 跳过={} 入库={}）",
                        index + 1, tsCodes.size, doneUnits.get() + resumedUnits.get(), totalUnits,
                        failedUnits.get(), emptyUnits.get(), resumedUnits.get(), savedRows.get()
                    )
                }
            }
        } catch (e: Exception) {
            // 走到这里说明是循环本身出错（单单元异常已在 executeUnit 内各自吞掉）
            stopReason = STOP_REASON_FAILED
            log.error("v2 合计同步异常终止", e)
        } finally {
            finish(stopReason)
        }
    }

    /** 执行一个「股票 × 任务类型」单元；任何异常都记一笔，绝不外抛 */
    private fun executeUnit(
        type: SyncLedgerTaskType,
        code: String,
        batchId: String,
        floor: LocalDate
    ) {
        try {
            // 账本记录（含 502 重试一次）由各 service 内部的 ledger.record 完成，
            // 这里只负责调起来并累计计数
            val result = when (type) {
                SyncLedgerTaskType.SHAREHOLDER_TOTAL -> shareholderTotalSyncService.syncShareholderTotal(
                    tsCode = code,
                    annDate = null,
                    enddate = null,
                    startDate = null,
                    endDate = null,
                    batchId = batchId,
                    minEndDate = floor
                )

                SyncLedgerTaskType.SHARE_OUT_BONUS -> shareOutBonusSyncService.syncShareOutBonus(
                    tsCode = code,
                    annDate = null,
                    recordDate = null,
                    exDate = null,
                    impAnnDate = null,
                    divProc = null,
                    batchId = batchId,
                    minEndDate = floor
                )

                // 已经在 resolveTaskTypes 里挡掉了，这里只是让 when 穷尽
                else -> throw BizException.badRequest("任务类型 ${type.code} 尚未接入合计同步")
            }

            doneUnits.incrementAndGet()
            savedRows.addAndGet(result.saved.toLong())
            skippedRows.addAndGet(result.skipped.toLong())
            if (result.saved == 0) {
                // 空数据不是失败：早期年份没有分红、或该股从未披露过股东户数，都是稳定现象。
                // 但要单独计数，否则「跑完 11166 个单元、入库 0 行」看不出是哪种情况
                emptyUnits.incrementAndGet()
            }
        } catch (e: Exception) {
            doneUnits.incrementAndGet()
            failedUnits.incrementAndGet()
            // 明细最多留 MAX_FAILURES_KEPT 条：11166 个单元全失败时全量保留会把响应体撑到几 MB，
            // 而排查问题只需要看前 200 条。真实失败数看 failedUnits
            if (failures.size < StockAllSyncSnapshot.MAX_FAILURES_KEPT) {
                failures.add(StockSyncFailure(type.code, code, briefMessage(e)))
            }
            log.warn("v2 合计同步：{} / {} 失败，继续下一只", code, type.code, e)
        }
    }

    /** 收尾：放锁、定格耗时。计数与失败明细**不清零**，留给 status 回看上一轮结果 */
    private fun finish(stopReason: String) {
        val elapsed = System.currentTimeMillis() - runStartedAtMs
        synchronized(lifecycleLock) {
            running.set(false)
            currentTsCode = null
            currentTaskType = null
            stopRequested = false
            finishedAt = LocalDateTime.now()
            lastElapsedMs = elapsed
        }
        log.info(
            "v2 合计同步结束 reason={} batch={} 股票={}/{} 单元={}/{}（跳过已成功={}失败={}空={}）" +
                " 入库={} 跳过行={} 耗时={}ms",
            stopReason, currentBatchId, doneStocks.get(), totalStocks,
            doneUnits.get() + resumedUnits.get(), totalUnits, resumedUnits.get(),
            failedUnits.get(), emptyUnits.get(), savedRows.get(), skippedRows.get(), elapsed
        )
        // 失败清单单独打一行 ERROR：这是「可以直接复制去补数」的索引，
        // 混在上面的 summary 里会被日志检索漏掉（summary 只给出个数）。
        // 这里只列前 50 个，全列会让一行日志变成几十 KB
        if (failedUnits.get() > 0) {
            val sample = failures.take(50).joinToString(",") { "${it.tsCode}/${it.taskType}" }
            log.error(
                "v2 合计同步存在失败单元 共{}个 batch={}（按批补：传同一个 batchId 再调一次即可，已成功的会自动跳过）；前{}个：{}",
                failedUnits.get(), currentBatchId, minOf(failures.size, 50), sample
            )
        }
    }

    /**
     * 解析任务类型入参。
     *
     * 只允许 SHAREHOLDER_TOTAL / SHARE_OUT_BONUS：日线一类一轮约 1600 万行、5 小时，
     * 塞进这个接口会让「3 小时」的耗时预期完全失真。等要接的时候再单独评估，
     * 而不是先放进来再靠文档提醒「别一起跑」。
     */
    private fun resolveTaskTypes(raw: List<String>?): List<SyncLedgerTaskType> {
        val requested = raw
            ?.flatMap { it.split(',') }
            ?.map { it.trim().uppercase() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?: emptyList()

        if (requested.isEmpty()) return DEFAULT_TASK_TYPES

        val unsupported = requested.filter { it !in SUPPORTED_CODES }
        if (unsupported.isNotEmpty()) {
            throw BizException.badRequest(
                "taskTypes 不支持 ${unsupported.joinToString(",")}；可选 $SUPPORTED_CODES" +
                    "（日线行情见 /api/v2/reptile/sync-stock-price，暂未纳入合计同步）"
            )
        }
        // 用 code 反查枚举，保持入参顺序（用户可能想先跑快的）
        return requested.map { code -> DEFAULT_TASK_TYPES.first { it.code == code } }
    }

    /** 断点续跑：账本里这一批已 SUCCESS / EMPTY 的单元集合；查询失败不阻断启动 */
    private fun loadDoneKeys(batchId: String): Set<String> {
        return try {
            ledgerMapper.selectByBatch(batchId)
                .filter { it.status == SyncLedgerStatus.SUCCESS || it.status == SyncLedgerStatus.EMPTY }
                .mapTo(HashSet()) { "${it.taskType}|${it.taskKey}" }
        } catch (e: Exception) {
            // 读账本失败就当作「没有已完成的」重跑：upsert 幂等，重跑只浪费上游请求，
            // 但比「因为查不到账本就拒绝启动」要好 —— 那样续跑功能会变成新的故障点
            log.warn("v2 合计同步：读取批次 {} 的账本失败，本轮按全量执行", batchId, e)
            emptySet()
        }
    }

    /** 单元键，与账本唯一键 (batch_id, task_type, task_key) 同构 */
    private fun unitKey(type: SyncLedgerTaskType, code: String): String = "${type.code}|$code"

    private fun resetCounters() {
        doneStocks.set(0)
        doneUnits.set(0)
        resumedUnits.set(0)
        failedUnits.set(0)
        emptyUnits.set(0)
        savedRows.set(0)
        skippedRows.set(0)
        failures.clear()
    }

    /** 异常 → 一句能直接展示的失败原因，不把整段堆栈塞进响应体 */
    private fun briefMessage(e: Exception): String {
        val message = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
        return if (message.length <= MAX_ERROR_LENGTH) message else message.take(MAX_ERROR_LENGTH) + "…"
    }

    /** 日期入参：空视为不传；同时接受 yyyy-MM-dd 和 yyyyMMdd（与指标全量接口一致） */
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

    /**
     * 新建批次时用哪个类型打前缀。
     *
     * batchId 形如 `SHAREHOLDER_TOTAL-20261209-190500-A1B2`，前缀只是给人看的：
     * 同一批可能同时含股东户数和分红，前缀取用户传入的第一个类型即可，
     * **不代表这一批只有这一类**（真正的归属看账本的 task_type 列）。
     */
    private fun resolveFirstType(types: List<SyncLedgerTaskType>): SyncLedgerTaskType = types.first()

    private companion object {
        /** 落库下限默认值：2015-01-01，与指标全量的起始年一致 */
        val DEFAULT_START_DATE: LocalDate = LocalDate.of(2015, 1, 1)

        val COMPACT: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE
        val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        const val STATE_IDLE = "IDLE"
        const val STATE_RUNNING = "RUNNING"
        const val STATE_STOPPING = "STOPPING"

        const val STOP_REASON_FINISHED = "FINISHED"
        const val STOP_REASON_STOPPED = "STOPPED"
        const val STOP_REASON_FAILED = "FAILED"

        /** 每处理多少只打一行进度 */
        const val PROGRESS_LOG_EVERY = 100

        /** 失败原因对外文案的最大长度 */
        const val MAX_ERROR_LENGTH = 200

        /** 合计同步当前支持的类型；日线刻意不在里面，见 [resolveTaskTypes] */
        val DEFAULT_TASK_TYPES: List<SyncLedgerTaskType> = listOf(
            SyncLedgerTaskType.SHAREHOLDER_TOTAL,
            SyncLedgerTaskType.SHARE_OUT_BONUS
        )

        val SUPPORTED_CODES: List<String> = DEFAULT_TASK_TYPES.map { it.code }
    }
}
