package com.example.StocktKtService.service.reptilecallv2.task

import com.example.StocktKtService.common.model.PageQuery
import com.example.StocktKtService.common.model.PageResult
import com.example.StocktKtService.common.config.BatchExecutorConfig
import com.example.StocktKtService.common.config.SyncTaskProperties
import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.exception.ErrorCode
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.model.reptilecallv2.task.SyncCheckpointSnapshot
import com.example.StocktKtService.model.reptilecallv2.task.SyncTaskDetailStatus
import com.example.StocktKtService.model.reptilecallv2.task.SyncTaskFailedDetailItem
import com.example.StocktKtService.model.reptilecallv2.task.SyncTaskFailedDetailPage
import com.example.StocktKtService.model.reptilecallv2.task.SyncTaskSnapshot
import com.example.StocktKtService.model.reptilecallv2.task.SyncTaskStatus
import com.example.StocktKtService.model.reptilecallv2.task.SyncTaskType
import com.example.StocktKtService.mybatis.entity.reptilecallv2.task.SyncTaskDetailEntity
import com.example.StocktKtService.mybatis.entity.reptilecallv2.task.SyncTaskEntity
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockCodeNameMapper
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.task.SyncCheckpointMapper
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.task.SyncTaskDetailMapper
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.task.SyncTaskMapper
import com.example.StocktKtService.service.reptilecall.DbTableProbeService
import com.example.StocktKtService.service.reptilecallv2.BalanceSheetSyncService
import com.example.StocktKtService.service.reptilecallv2.CashflowStatementSyncService
import com.example.StocktKtService.service.reptilecallv2.DerivedMetricSyncService
import com.example.StocktKtService.service.reptilecallv2.IncomeStatementSyncService
import com.example.StocktKtService.service.reptilecallv2.IndustrySyncService
import com.example.StocktKtService.service.reptilecallv2.ShareOutBonusSyncService
import com.example.StocktKtService.service.reptilecallv2.ShareholderTotalSyncService
import com.example.StocktKtService.service.reptilecallv2.StockCodeNameSyncService
import com.example.StocktKtService.service.reptilecallv2.StockIndicatorSyncService
import com.example.StocktKtService.service.reptilecallv2.StockPriceSyncService
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicInteger

/**
 * 全量同步任务 v2 的编排与执行（对应 sync_task_v2 / sync_task_detail_v2 / sync_checkpoint_v2）。
 *
 * 生命周期：
 *   create  校验入参 → 展开明细（一次性批量落库）→ 任务 PENDING
 *           （sync_mode=FULL 全量；股东户数 / 分红送股传了日期时为 RANGE 按公告日区间更新）
 *   checkpoint 查某任务类型的最近水位（sync_checkpoint_v2），供前端回填开始日期做增量更新
 *   start   领取任务（PENDING/PAUSED/遗留 RUNNING → RUNNING）→ 提交后台线程池 → 立即返回快照
 *   pause   执行中：置协作式暂停标志，当前明细跑完后停下，任务置 PAUSED、未执行明细保留 PENDING；
 *           非执行中（PENDING / 上次进程遗留的 RUNNING）：直接置 PAUSED
 *   retry   已结束且有 FAILED 明细的任务 → 原地把 FAILED 明细重置为 PENDING、任务打回 PENDING（不新建任务），
 *           已成功的明细不动，由调用方再 start 继续；重跑成功后同一 task_no 直接变 SUCCESS
 *
 * 明细状态与任务状态（为什么不把 0 行当失败）：
 *   - 每日指标的非交易日、股东/分红某些股票无历史，上游都正常返回 0 行，记 EMPTY，不算 FAILED、不参与重跑；
 *   - 例外：整表快照类（STOCK_BASIC / INDUSTRY）返回 0 行必然是异常，
 *     按 FAILED 记（否则空快照会被当成成功）。
 *
 * 并发与恢复：
 *   - 单实例同一时刻只允许一个任务在跑（activeTaskId + lifecycleLock，等价于旧的 running 标志）；
 *     第二个 start 返回 409，不排队。
 *   - 一个任务内部按配置 stock.sync.task.concurrency 起 N 个 worker 并发跑明细（默认 1 = 串行），
 *     共享队列抢单、claimDetail 条件更新防重；worker 全部结束后才收尾（CountDownLatch）。
 *   - 暂停不杀线程，只置 @Volatile stopRequested；worker 与等待都按 500ms 切片检查，
 *     点暂停后最迟当前在跑的那几条（每条最长 60s 读超时）跑完即停。
 *   - 进程被杀：任务停在 RUNNING、当前明细停在 RUNNING。再次 start 该任务时先把 RUNNING 明细重置
 *     为 PENDING 继续，已成功的不会重跑（明细状态就是断点）；attempt_count 会记为本次执行。
 *   - 任务收尾（重算计数 + 写终态 + 成功时推进水位线）用本地事务包住（此时没有 HTTP 调用）；
 *     明细执行本身绝不包事务（HTTP 读超时 60s，占连接是反模式，与 v2 各同步 service 的约定一致）。
 *
 * 成功/失败判定：
 *   - SUCCESS：所有明细都处理完且 failed_count = 0（SUCCESS + EMPTY 都算成功）
 *   - PARTIAL_SUCCESS：有成功/空结果，也有 FAILED（可按任务号查失败明细并 retry）
 *   - FAILED：所有明细都失败（或任务级异常且已无待执行明细）
 *   - 只有 SUCCESS 才推进 checkpoint；PARTIAL_SUCCESS/FAILED/PAUSED 都不推进，
 *     防止失败窗口被下一轮增量当成「已同步」永久跳过；重跑在同一任务上执行，成功后由它推进。
 */
@Service
class SyncTaskService(
    private val taskMapper: SyncTaskMapper,
    private val detailMapper: SyncTaskDetailMapper,
    private val checkpointMapper: SyncCheckpointMapper,
    private val stockCodeNameMapper: StockCodeNameMapper,
    private val stockCodeNameSyncService: StockCodeNameSyncService,
    private val stockIndicatorSyncService: StockIndicatorSyncService,
    private val stockPriceSyncService: StockPriceSyncService,
    private val shareholderTotalSyncService: ShareholderTotalSyncService,
    private val shareOutBonusSyncService: ShareOutBonusSyncService,
    private val incomeStatementSyncService: IncomeStatementSyncService,
    private val balanceSheetSyncService: BalanceSheetSyncService,
    private val cashflowStatementSyncService: CashflowStatementSyncService,
    private val industrySyncService: IndustrySyncService,
    private val derivedMetricSyncService: DerivedMetricSyncService,
    private val dbTableProbeService: DbTableProbeService,
    private val properties: SyncTaskProperties,
    private val objectMapper: ObjectMapper,
    transactionManager: PlatformTransactionManager,
    @Qualifier(BatchExecutorConfig.SYNC_TASK_EXECUTOR)
    private val executor: ThreadPoolTaskExecutor
) {

    private val log = logger()

    /** 本地事务模板：只包本地 DB 写（创建任务 / 收尾 / 推进水位），绝不包上游 HTTP 调用 */
    private val tx = TransactionTemplate(transactionManager)

    /** 只保护 start / pause / 收尾之间的状态切换（内部没有 IO） */
    private val lifecycleLock = Any()

    /** 当前在后台执行的任务 id；null = 空闲。唯一权威来源，快照状态以 DB 为准 */
    @Volatile
    private var activeTaskId: Long? = null

    /** 暂停请求标志：HTTP 线程写、执行线程读，必须 @Volatile（缺了可能被 JIT 缓存，点暂停不停） */
    @Volatile
    private var stopRequested = false

    // =========================================================================
    // 对外接口
    // =========================================================================

    /**
     * 创建全量同步任务并展开明细（任务落 PENDING，不自动开始）。
     *
     * @param taskName  任务名称（必填，<=128 字符）
     * @param taskType  STOCK_BASIC / PRICE_DAILY / FINANCIAL_INDICATOR / SHAREHOLDER_TOTAL / SHARE_OUT_BONUS /
     *                  INCOME_STATEMENT / BALANCE_SHEET / CASHFLOW_STATEMENT / INDUSTRY
     * @param startDate 除全市场快照类（STOCK_BASIC / INDUSTRY）外都接收，YYYYMMDD；
     *                  不传默认 20150101。
     *                  SHAREHOLDER_TOTAL / SHARE_OUT_BONUS 是「可选时间窗口」：不传日期按股票逐只全量，
     *                  传了（任一）按公告日区间逐日展开增量，syncMode=RANGE
     * @param endDate   同上；不传默认今天，晚于今天按今天截断
     */
    fun createTask(
        taskName: String?,
        taskType: String?,
        startDate: String?,
        endDate: String?
    ): SyncTaskSnapshot {
        ensureTablesReady()
        val name = requireTaskName(taskName)
        val type = SyncTaskType.parse(taskType)
        val startRaw = startDate?.trim().orEmpty()
        val endRaw = endDate?.trim().orEmpty()
        val hasRange = startRaw.isNotEmpty() || endRaw.isNotEmpty()

        // 整表快照类任务不接收时间参数：传了就 400，避免调用方以为传了会生效
        if (!type.needsDateRange && hasRange) {
            throw BizException.badRequest(
                "任务类型 ${type.name}（${type.label}）不接受 startDate/endDate；" +
                    "仅全市场快照类任务（STOCK_BASIC / INDUSTRY）不支持时间范围，其余类型均可传"
            )
        }

        val plan = when (type) {
            // 整表快照类：一次上游调用拉全量（股票基础信息 / 申万行业分类+成分股），明细只有 1 条 ALL
            SyncTaskType.STOCK_BASIC,
            SyncTaskType.INDUSTRY -> buildSnapshotPlan()
            SyncTaskType.PRICE_DAILY -> buildPriceDailyPlan(startRaw, endRaw)
            SyncTaskType.FINANCIAL_INDICATOR -> buildIndicatorPlan(startRaw, endRaw)
            // 股东户数 / 分红送股：没传日期 = 按股票逐只拉全历史（全量）；传了日期 = 按公告日逐日展开（区间更新）
            SyncTaskType.SHAREHOLDER_TOTAL,
            SyncTaskType.SHARE_OUT_BONUS ->
                if (hasRange) buildAnnouncementDayPlan(type, startRaw, endRaw) else buildByStockPlan(type)
            SyncTaskType.INCOME_STATEMENT,
            SyncTaskType.BALANCE_SHEET,
            SyncTaskType.CASHFLOW_STATEMENT -> buildStatementPlan(type, startRaw, endRaw)
            // 衍生指标：按季度末报告期展开（一期一条明细），执行时纯本地重算，不调上游
            SyncTaskType.DERIVED_METRIC -> buildDerivedMetricPlan(startRaw, endRaw)
        }
        // 除衍生指标外一律推进水位：全量跑完水位到 data_end_date（全量=创建当天）；区间更新跑完水位到窗口止日
        val syncMode = if (type.byAnnouncementRange() && hasRange) SYNC_MODE_RANGE else SYNC_MODE_FULL
        val advanceCheckpoint = if (type.advancesCheckpoint) 1 else 0
        return persistTask(name, type, syncMode, advanceCheckpoint = advanceCheckpoint, plan = plan)
    }

    /**
     * 查询某任务类型的最近水位（sync_checkpoint_v2，scope_key=ALL）。
     *
     * 前端切换任务类型时调用，把 cursorDate 回填到开始日期，结束日期保持今天，再调用 createTask；
     * 无记录（或 cursor_date 为空）时 cursorDate 返回 null，由前端按全量默认窗口处理。
     * 三张财务报表的 cursorDate 是上次任务窗口的结束日期，回填后本次从该日接着增量同步。
     *
     *
     * @param taskType STOCK_BASIC / PRICE_DAILY / FINANCIAL_INDICATOR / SHAREHOLDER_TOTAL / SHARE_OUT_BONUS /
     *                 INCOME_STATEMENT / BALANCE_SHEET / CASHFLOW_STATEMENT / INDUSTRY
     */
    fun checkpoint(taskType: String?): SyncCheckpointSnapshot {
        ensureTablesReady()
        val type = SyncTaskType.parse(taskType)
        val row = checkpointMapper.selectOne(type.name, SCOPE_GLOBAL)
        return SyncCheckpointSnapshot(
            taskType = type.name,
            taskTypeLabel = type.label,
            supportsIncremental = type.needsDateRange && type.advancesCheckpoint,
            cursorName = row?.cursorName,
            cursorDate = row?.cursorDate?.toString(),
            lastSuccessAt = row?.lastSuccessAt?.format(TIME_FORMAT),
            lastTaskId = row?.lastTaskId,
            updatedAt = row?.updatedAt?.format(TIME_FORMAT)
        )
    }

    /** 任务主行 + 明细一次性落库（同一事务），返回任务快照 */
    private fun persistTask(
        name: String,
        type: SyncTaskType,
        syncMode: String,
        advanceCheckpoint: Int,
        plan: TaskPlan
    ): SyncTaskSnapshot {
        val taskNo = newTaskNo(type)
        val task = SyncTaskEntity(
            taskNo = taskNo,
            taskName = name,
            taskType = type.name,
            syncMode = syncMode,
            status = SyncTaskStatus.PENDING.name,
            paramsJson = plan.paramsJson,
            dataStartDate = plan.dataStartDate,
            dataEndDate = plan.dataEndDate,
            advanceCheckpoint = advanceCheckpoint,
            detailCount = plan.details.size
        )

        // 任务主行 + 几千条明细必须一起成功：否则会出现「任务在但没明细」或「明细在但查不到任务」
        val taskId = tx.execute {
            taskMapper.insert(task)
            val id = task.id ?: throw BizException.systemError("创建同步任务失败：未返回任务主键")
            plan.details.chunked(DETAIL_INSERT_BATCH).forEach { chunk ->
                detailMapper.insertBatch(chunk.map { it.copy(taskId = id) })
            }
            id
        } ?: throw BizException.systemError("创建同步任务失败，请稍后重试")

        val saved = taskMapper.selectById(taskId)
            ?: throw BizException.systemError("创建同步任务后读取失败，请稍后重试")
        log.info(
            "创建同步任务 taskNo={} name={} type={} mode={} 明细数={} 窗口={}~{}",
            taskNo, name, type.name, syncMode, saved.detailCount,
            saved.dataStartDate ?: "-", saved.dataEndDate ?: "-"
        )
        return toSnapshot(saved)
    }

    /**
     * 开始任务：把 PENDING / PAUSED / 遗留 RUNNING 置为 RUNNING 并提交后台执行，立即返回 RUNNING 快照。
     *
     * @throws BizException 409 已有任务在执行（或另一个遗留 RUNNING 任务挡路）、400 终态/无待执行明细
     */
    fun start(taskNo: String?): SyncTaskSnapshot {
        ensureTablesReady()
        val task = requireTask(taskNo)
        val taskId = task.id ?: throw BizException.systemError("任务缺少主键 id")
        val intervalMs = resolveIntervalMs()
        // 启动前先校验并发配置，非法直接 500 拒掉，不留 RUNNING 脏状态
        val concurrency = resolveConcurrency()

        val started = synchronized(lifecycleLock) {
            activeTaskId?.let { activeId ->
                if (activeId == taskId) {
                    throw BizException.conflict("任务 ${task.taskNo} 正在执行中，请先暂停或等待结束")
                }
                val active = runCatching { taskMapper.selectById(activeId) }.getOrNull()
                val label = active?.let { "${it.taskNo}（${it.taskName}）" } ?: activeId.toString()
                throw BizException.conflict("已有同步任务在后台执行：$label，请先暂停或等待结束")
            }

            // 上个进程被杀会留下 RUNNING 任务：除了本任务自身可续跑，其它 RUNNING 任务先挡住，
            // 否则库里会同时出现两个「RUNNING」但实际只有一个在跑，状态不可信。
            val otherRunning = taskMapper.selectByStatus(SyncTaskStatus.RUNNING.name)
                .filter { it.id != taskId }
            if (otherRunning.isNotEmpty()) {
                val other = otherRunning.first()
                throw BizException.conflict(
                    "任务 ${other.taskNo} 处于 RUNNING（可能是上次进程中断遗留），请先调用 " +
                        "/api/v2/reptile/sync-task/start?taskNo=${other.taskNo} 续跑，" +
                        "或 /pause?taskNo=${other.taskNo} 标记暂停"
                )
            }

            when (task.status) {
                SyncTaskStatus.PENDING.name,
                SyncTaskStatus.PAUSED.name,
                SyncTaskStatus.RUNNING.name -> Unit
                else -> throw BizException.badRequest(
                    "任务 ${task.taskNo} 当前状态为 ${task.status}，已结束不能直接开始；" +
                        "如有失败明细请先调用 /api/v2/reptile/sync-task/retry?taskNo=${task.taskNo} 重置失败明细"
                )
            }

            // 先把上次进程中断时停在 RUNNING 的那条明细放回 PENDING，再确认还有没有可执行明细
            detailMapper.resetRunningToPending(taskId)
            val pending = detailMapper.countByTaskIdAndStatus(taskId, SyncTaskDetailStatus.PENDING.name)
            if (pending <= 0) {
                throw BizException.badRequest(
                    "任务 ${task.taskNo} 没有待执行的明细，无法开始；" +
                        "如存在失败明细请先调用 /api/v2/reptile/sync-task/retry?taskNo=${task.taskNo} 重置失败明细"
                )
            }

            if (taskMapper.markRunning(taskId, nowToSecond()) == 0) {
                throw BizException.conflict("任务 ${task.taskNo} 状态已变化，请刷新状态后重试")
            }
            activeTaskId = taskId
            stopRequested = false
            try {
                executor.execute { runTask(taskId, intervalMs) }
            } catch (e: Exception) {
                activeTaskId = null
                stopRequested = false
                runCatching { taskMapper.markFinished(taskId, SyncTaskStatus.PAUSED.name, null, null) }
                throw BizException.systemError("提交同步任务到后台执行失败，请稍后重试", e)
            }
            taskMapper.selectById(taskId)
                ?: throw BizException.systemError("任务已启动但读取状态失败，请稍后通过 status 查询")
        }
        log.info(
            "同步任务已开始 taskNo={} 待执行明细={} 并发={} 明细间隔={}ms",
            started.taskNo, detailMapper.countByTaskIdAndStatus(taskId, SyncTaskDetailStatus.PENDING.name), concurrency, intervalMs
        )
        return toSnapshot(started)
    }

    /**
     * 暂停任务（幂等）。
     *
     * - 正在执行：置暂停标志并立刻返回（pausePending=true），执行线程跑完当前明细后停下并置 PAUSED；
     * - 非执行中（PENDING / 上次进程遗留的 RUNNING）：直接把任务与未完成明细置为 PAUSED；
     * - 已是 PAUSED / 终态：不动，返回当前快照（重复点暂停不报错）。
     */
    fun pause(taskNo: String?): SyncTaskSnapshot {
        ensureTablesReady()
        val task = requireTask(taskNo)
        val taskId = task.id ?: throw BizException.systemError("任务缺少主键 id")
        return synchronized(lifecycleLock) {
            if (activeTaskId == taskId) {
                stopRequested = true
                log.info("同步任务收到暂停请求 taskNo={}（当前明细跑完后停止，未执行明细保留 PENDING）", task.taskNo)
                val latest = taskMapper.selectById(taskId) ?: task
                toSnapshot(latest, pausePending = latest.status == SyncTaskStatus.RUNNING.name)
            } else {
                when (task.status) {
                    SyncTaskStatus.RUNNING.name -> {
                        detailMapper.resetRunningToPending(taskId)
                        taskMapper.markFinished(taskId, SyncTaskStatus.PAUSED.name, null, null)
                        log.info("同步任务不在本进程执行（上次进程遗留 RUNNING），已标记为 PAUSED taskNo={}", task.taskNo)
                        toSnapshot(taskMapper.selectById(taskId) ?: task)
                    }
                    SyncTaskStatus.PENDING.name -> {
                        taskMapper.markFinished(taskId, SyncTaskStatus.PAUSED.name, null, null)
                        log.info("同步任务尚未开始，已标记为 PAUSED taskNo={}", task.taskNo)
                        toSnapshot(taskMapper.selectById(taskId) ?: task)
                    }
                    else -> toSnapshot(task)
                }
            }
        }
    }

    /**
     * 删除同步任务（只删任务主行与明细行，已同步的业务数据和水位保留）。
     *
     * - 执行中的任务（本进程 activeTaskId 命中或 DB 状态为 RUNNING）返回 409，避免后台线程写完收尾时找不到任务、
     *   水位不推进且占位不释放；上次进程遗留的 RUNNING 需先调 pause 转 PAUSED 再删；
     * - 其余状态（PENDING / PAUSED / SUCCESS / PARTIAL_SUCCESS / FAILED 等）在同一事务内删除明细与任务主行；
     * - 绝不触碰 sync_checkpoint_v2 与业务数据表：水位不会回退，后续增量 / 全量同步按原逻辑继续。
     */
    fun delete(taskNo: String?): SyncTaskSnapshot {
        ensureTablesReady()
        val task = requireTask(taskNo)
        val taskId = task.id ?: throw BizException.systemError("任务缺少主键 id")
        return synchronized(lifecycleLock) {
            // 锁内重新读取，避免检查后、删除前被 start 抢先改成 RUNNING
            val latest = taskMapper.selectById(taskId)
                ?: throw BizException(ErrorCode.NOT_FOUND.code, "任务不存在：${task.taskNo}")
            if (activeTaskId == taskId || latest.status == SyncTaskStatus.RUNNING.name) {
                throw BizException.conflict(
                    "任务 ${latest.taskNo} 正在执行中，请先暂停或等待执行结束后再删除"
                )
            }
            tx.executeWithoutResult {
                detailMapper.deleteByTaskId(taskId)
                taskMapper.deleteById(taskId)
            }
            log.info(
                "删除同步任务 taskNo={} type={} status={} 明细数={}（业务数据与水位保留）",
                latest.taskNo, latest.taskType, latest.status, latest.detailCount
            )
            toSnapshot(latest)
        }
    }

    /** 查询任务状态快照 */
    fun snapshot(taskNo: String?): SyncTaskSnapshot {
        ensureTablesReady()
        val task = requireTask(taskNo)
        val pausePending = activeTaskId == task.id && stopRequested
        return toSnapshot(task, pausePending)
    }

    /**
     * 查某任务的失败明细（分页，按明细 id 升序）。
     *
     * @param page 页码，从 1 开始，默认 1
     * @param size 每页条数，默认 20，范围 1~200
     */
    fun failedDetails(taskNo: String?, page: Int?, size: Int?): SyncTaskFailedDetailPage {
        ensureTablesReady()
        val task = requireTask(taskNo)
        val taskId = task.id ?: throw BizException.systemError("任务缺少主键 id")
        val pageQuery = PageQuery.of(page, size, DEFAULT_PAGE_SIZE, MAX_PAGE_SIZE)
        val total = detailMapper.countFailedByTaskId(taskId)
        val items = if (total == 0L) {
            emptyList()
        } else {
            detailMapper.selectFailedPage(taskId, pageQuery.offset, pageQuery.size).map { toFailedItem(it) }
        }
        return SyncTaskFailedDetailPage(
            taskNo = task.taskNo,
            taskName = task.taskName,
            taskStatus = task.status,
            page = PageResult.of(items, total, pageQuery.page, pageQuery.size)
        )
    }

    /**
     * 重跑失败明细（原任务就地重置，不新建任务）。
     *
     * 仅允许已结束且存在 FAILED 明细的任务（PARTIAL_SUCCESS / FAILED）：
     * 把该任务的 FAILED 明细重置为 PENDING、任务状态打回 PENDING、清掉上次结束时间与错误，
     * 已 SUCCESS / EMPTY 的明细保持不动；返回 PENDING 快照，需要再调用 start 继续执行。
     * 同一 task_no 重跑成功后状态直接变 SUCCESS、failed_count 归 0，不再有并行的重跑任务行。
     */
    fun retry(taskNo: String?): SyncTaskSnapshot {
        ensureTablesReady()
        val task = requireTask(taskNo)
        val taskId = task.id ?: throw BizException.systemError("任务缺少主键 id")
        return synchronized(lifecycleLock) {
            if (activeTaskId == taskId) {
                throw BizException.conflict("任务 ${task.taskNo} 正在执行中，请先暂停或等待结束")
            }
            when (task.status) {
                SyncTaskStatus.PARTIAL_SUCCESS.name, SyncTaskStatus.FAILED.name -> Unit
                SyncTaskStatus.SUCCESS.name -> throw BizException.badRequest(
                    "任务 ${task.taskNo} 已全部成功，没有失败明细，无需重跑"
                )
                else -> throw BizException.badRequest(
                    "任务 ${task.taskNo} 当前状态为 ${task.status}，尚未结束；请先开始/续跑该任务，结束后再重跑失败明细"
                )
            }

            val failedCount = detailMapper.countByTaskIdAndStatus(taskId, SyncTaskDetailStatus.FAILED.name)
            if (failedCount <= 0) {
                throw BizException.badRequest(
                    "任务 ${task.taskNo} 没有失败明细（failed_count=${task.failedCount}），无需重跑"
                )
            }

            // 明细重置 + 任务打回 PENDING + 计数重算必须同一事务：否则会出现「任务是 PENDING 但失败明细还在」的中间态
            val moved = tx.execute {
                val n = detailMapper.resetFailedToPending(taskId)
                if (taskMapper.resetToPending(taskId) == 0) {
                    throw BizException.conflict("任务 ${task.taskNo} 状态已变化，请刷新状态后重试")
                }
                taskMapper.recomputeCounters(taskId)
                n
            } ?: 0

            val saved = taskMapper.selectById(taskId)
                ?: throw BizException.systemError("重置任务状态后读取失败，请稍后重试")
            log.info(
                "任务就地重跑：失败明细已重置为 PENDING taskNo={} 重置数={} 待执行数={}",
                task.taskNo, moved,
                saved.detailCount - saved.successCount - saved.emptyCount - saved.failedCount
            )
            toSnapshot(saved)
        }
    }

    /**
     * 任务分页列表（按 id 倒序）。
     *
     * @param status   任务状态过滤，可空
     * @param taskType 任务类型过滤，可空
     * @param startTime 创建时间起（闭区间），支持 yyyy-MM-dd / yyyy-MM-dd HH:mm:ss / yyyyMMdd；可空
     * @param endTime   创建时间止（闭区间），只传日期表示到当天 23:59:59；可空
     * @param page      页码，从 1 开始，默认 1
     * @param size      每页条数，默认 20，范围 1~100
     */
    fun list(
        status: String?,
        taskType: String?,
        startTime: String?,
        endTime: String?,
        page: Int?,
        size: Int?
    ): PageResult<SyncTaskSnapshot> {
        ensureTablesReady()
        val statusFilter = status?.trim()?.uppercase().orEmpty()
        if (statusFilter.isNotEmpty() && SyncTaskStatus.values().none { it.name == statusFilter }) {
            throw BizException.badRequest(
                "不支持的任务状态：$status，可选值：" + SyncTaskStatus.values().joinToString(" / ") { it.name }
            )
        }
        val typeFilter = if (taskType.isNullOrBlank()) null else SyncTaskType.parse(taskType).name
        val pageQuery = PageQuery.of(page, size, DEFAULT_LIST_SIZE, MAX_LIST_SIZE)
        val createTimeFrom = parseListTime(startTime, "startTime", endOfRange = false)
        val createTimeTo = parseListTime(endTime, "endTime", endOfRange = true)
        if (createTimeFrom != null && createTimeTo != null && !createTimeFrom.isBefore(createTimeTo)) {
            throw BizException.badRequest("startTime 不能晚于 endTime")
        }
        val statusValue = statusFilter.ifEmpty { null }
        val total = taskMapper.countRecent(statusValue, typeFilter, createTimeFrom, createTimeTo)
        val items = if (total == 0L) {
            emptyList()
        } else {
            taskMapper.selectRecent(
                statusValue, typeFilter, createTimeFrom, createTimeTo, pageQuery.offset, pageQuery.size
            ).map { toSnapshot(it) }
        }
        return PageResult.of(items, total, pageQuery.page, pageQuery.size)
    }

    /**
     * 解析列表接口的时间过滤参数（按任务创建时间 created_at，DATETIME 秒级精度）。
     *
     * @return 闭区间下界；或右开区间上界（结束时间 + 1 秒 / 只传日期取次日 00:00:00，覆盖当天全天）
     */
    private fun parseListTime(raw: String?, name: String, endOfRange: Boolean): LocalDateTime? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        // 只给日期：开始取当天 00:00:00；结束取次日 00:00:00
        val date = try {
            if (text.contains('-') && !text.contains(':') && !text.contains('T')) {
                LocalDate.parse(text, DateTimeFormatter.ISO_LOCAL_DATE)
            } else if (!text.contains('-') && !text.contains(':')) {
                LocalDate.parse(text, COMPACT_DATE)
            } else {
                null
            }
        } catch (_: DateTimeParseException) {
            null
        }
        if (date != null) {
            return if (endOfRange) date.plusDays(1).atStartOfDay() else date.atStartOfDay()
        }
        val dateTime = try {
            if (text.contains('T')) {
                LocalDateTime.parse(text, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
            } else {
                LocalDateTime.parse(text, TIME_FORMAT)
            }
        } catch (_: DateTimeParseException) {
            throw BizException.badRequest("$name 格式不正确：$raw；支持 yyyy-MM-dd、yyyy-MM-dd HH:mm:ss、yyyyMMdd")
        }
        return if (endOfRange) dateTime.plusSeconds(1) else dateTime
    }

    // =========================================================================
    // 明细展开（create 时一次性生成）
    // =========================================================================

    private data class TaskPlan(
        val dataStartDate: LocalDate?,
        val dataEndDate: LocalDate?,
        val paramsJson: String,
        val details: List<SyncTaskDetailEntity>
    )

    /**
     * 整表快照类：股票基础信息 / 申万行业（分类树 + 当前成分股）。
     * 明细只有 1 条 ALL：申万行业这一条内部依次调两次上游（分类、成分），两张表各自整表替换；
     * 失败重跑的最小粒度就是这一条明细（两表都幂等重做）。
     * data_end_date 记创建当天（快照基准日）；两类快照任务都不推进水位，见 [advanceCheckpoint]。
     */
    private fun buildSnapshotPlan(): TaskPlan {
        val today = LocalDate.now()
        val params = jsonOf(mapOf("scope" to SCOPE_ALL_VALUE))
        return TaskPlan(
            dataStartDate = null,
            dataEndDate = today,
            paramsJson = params,
            details = listOf(detail(bizKey = "ALL", bizDate = null, tsCode = null, paramsJson = params))
        )
    }

    /**
     * 每日指标：按交易日逐日展开（工作日，周一至周五）。
     *
     * 为什么不按区间整段拉：daily_basic 单次上限 6000 行，跨 2 天全市场就触顶被截断；
     * 一个交易日全市场约 5500 行，正好一次。周末不生成明细；法定节假日仍会生成（工作日），
     * 上游返回空列表记 EMPTY，不影响正确性（一年约十几次空调用）。
     */
    private fun buildPriceDailyPlan(startRaw: String, endRaw: String): TaskPlan {
        val (start, end) = resolveWindow(startRaw, endRaw)
        val details = mutableListOf<SyncTaskDetailEntity>()
        var day = start
        while (!day.isAfter(end)) {
            if (day.dayOfWeek != DayOfWeek.SATURDAY && day.dayOfWeek != DayOfWeek.SUNDAY) {
                val compact = day.format(COMPACT_DATE)
                details += detail(
                    bizKey = "DATE:$compact",
                    bizDate = day,
                    tsCode = null,
                    paramsJson = jsonOf(mapOf("tradeDate" to compact))
                )
            }
            day = day.plusDays(1)
        }
        if (details.isEmpty()) {
            throw BizException.badRequest(
                "时间范围 ${start.format(COMPACT_DATE)}~${end.format(COMPACT_DATE)} 内没有工作日（周一至周五），" +
                    "无法展开每日指标同步明细"
            )
        }
        return TaskPlan(
            dataStartDate = start,
            dataEndDate = end,
            paramsJson = windowParams(start, end),
            details = details
        )
    }

    /**
     * 关键指标：按季度末报告期展开（03-31/06-30/09-30/12-31，区间内每期 1 条明细）。
     *
     * 为什么不按股票展开：fina_indicator_vip 是「一个报告期 × 全市场」约 7000 行，
     * 2015 年至今约 47 期 = 47 次调用；按股票则要 5500+ 次且每次只回 100 多行。
     * data_end_date 记最后报告期末（不是今天）：水位语义是 END_DATE，填今天会让水位变成非季末。
     */
    private fun buildIndicatorPlan(startRaw: String, endRaw: String): TaskPlan {
        val (start, end) = resolveWindow(startRaw, endRaw)
        val periods = quarterEndsBetween(start, end)
        if (periods.isEmpty()) {
            throw BizException.badRequest(
                "时间范围 ${start.format(COMPACT_DATE)}~${end.format(COMPACT_DATE)} 内没有季度末报告期" +
                    "（03-31 / 06-30 / 09-30 / 12-31），无法展开关键指标同步明细"
            )
        }
        val details = periods.map { period ->
            val compact = period.format(COMPACT_DATE)
            detail(
                bizKey = "PERIOD:$compact",
                bizDate = period,
                tsCode = null,
                paramsJson = jsonOf(mapOf("period" to compact))
            )
        }
        return TaskPlan(
            dataStartDate = periods.first(),
            dataEndDate = periods.last(),
            paramsJson = windowParams(start, end),
            details = details
        )
    }

    /**
     * 衍生指标：按季度末报告期展开（与关键指标同样的季度末切分，一期 1 条明细）。
     * 执行时不调上游，只读本地分红送股 / 利润表 / 每日指标重算该期的 fenhongtotal、fenhonglv；
     * 纯本地可反复重跑，不推进水位（advance_checkpoint=0）。
     */
    private fun buildDerivedMetricPlan(startRaw: String, endRaw: String): TaskPlan {
        val (start, end) = resolveWindow(startRaw, endRaw)
        val periods = quarterEndsBetween(start, end)
        if (periods.isEmpty()) {
            throw BizException.badRequest(
                "时间范围 ${start.format(COMPACT_DATE)}~${end.format(COMPACT_DATE)} 内没有季度末报告期" +
                    "（03-31 / 06-30 / 09-30 / 12-31），无法展开衍生指标同步明细"
            )
        }
        val details = periods.map { period ->
            val compact = period.format(COMPACT_DATE)
            detail(
                bizKey = "PERIOD:$compact",
                bizDate = period,
                tsCode = null,
                paramsJson = jsonOf(mapOf("period" to compact))
            )
        }
        return TaskPlan(
            dataStartDate = periods.first(),
            dataEndDate = periods.last(),
            paramsJson = windowParams(start, end),
            details = details
        )
    }

    /**
     * 历史股东户数 / 分红送股 · 全量模式（未传 startDate/endDate）：按股票逐只展开
     * （明细 = 一只股票，调用 tsCode 口径拉该股全历史）。
     *
     * 为什么不按公告日/报告期整段拉：全市场口径单次上限 5500（股东）/ 3000（分红）行，
     * 一期/一段区间就触顶截断，且截断后无法按股票定位重跑；逐只拉每只约 90~110 行，安全且失败重跑粒度正好是一只。
     * 名单取 stock_code_name_v2（与业务表同一套 ts_code）；空表时拒绝创建并提示先跑 STOCK_BASIC。
     * 整任务成功后水位记到 data_end_date（创建当天），表示「截至该日全市场全历史已覆盖」。
     */
    private fun buildByStockPlan(type: SyncTaskType): TaskPlan {
        val codes = requireStockCodes(type)
        val today = LocalDate.now()
        val details = codes.map { code ->
            detail(
                bizKey = "TS:$code",
                bizDate = null,
                tsCode = code,
                paramsJson = jsonOf(mapOf("tsCode" to code))
            )
        }
        return TaskPlan(
            dataStartDate = null,
            dataEndDate = today,
            paramsJson = jsonOf(mapOf("scope" to SCOPE_ALL_VALUE, "stockCount" to codes.size)),
            details = details
        )
    }

    /**
     * 历史股东户数 / 分红送股 · 按公告日区间更新模式（传了 startDate 或 endDate）：
     * 区间内**每个自然日**展开 1 条（股东户数）或 2 条（分红送股双通道），执行时按单日公告拉全市场。
     *
     * 四个刻意的选择：
     * 1. **按自然日而不是工作日**：实测分红 ann_date 大量落在周六（调休日），按工作日展开会漏公告；
     * 2. **不用公告日区间直接查上游**：股东户数 start_date/end_date 单周就可达 7074 行，
     *    超过 5500 行上限会被静默截断；分红上游干脆只收单日 ann_date。逐日后单日最大
     *    2020 行（股东）/ 1777 行（分红），都在上限内；
     * 3. **分红送股双通道**：同一 (ts_code, end_date, div_proc) 从预案变「实施」时可能只改 imp_ann_date、
     *    ann_date 不变，只扫 ann_date 会漏状态推进 → 每天两条：
     *    ANN:yyyyMMdd（annDate 通道）+ IMP:yyyyMMdd（impAnnDate 通道）；
     * 4. **data_end_date = 窗口止日**：整任务成功后水位推进到 endDate，下次回填即从这里接着增量。
     */
    private fun buildAnnouncementDayPlan(type: SyncTaskType, startRaw: String, endRaw: String): TaskPlan {
        val (start, end) = resolveWindow(startRaw, endRaw)
        val dualChannel = type == SyncTaskType.SHARE_OUT_BONUS
        val details = mutableListOf<SyncTaskDetailEntity>()
        var day = start
        while (!day.isAfter(end)) {
            val compact = day.format(COMPACT_DATE)
            details += detail(
                bizKey = "ANN:$compact",
                bizDate = day,
                tsCode = null,
                paramsJson = jsonOf(mapOf("annDate" to compact))
            )
            if (dualChannel) {
                details += detail(
                    bizKey = "IMP:$compact",
                    bizDate = day,
                    tsCode = null,
                    paramsJson = jsonOf(mapOf("impAnnDate" to compact))
                )
            }
            day = day.plusDays(1)
        }
        val compactStart = start.format(COMPACT_DATE)
        val compactEnd = end.format(COMPACT_DATE)
        return TaskPlan(
            dataStartDate = start,
            dataEndDate = end,
            paramsJson = jsonOf(
                linkedMapOf(
                    "scope" to SCOPE_ALL_VALUE,
                    "startDate" to compactStart,
                    "endDate" to compactEnd
                )
            ),
            details = details
        )
    }

    /** 股东户数 / 分红送股：不传日期=按股票全量，传日期=按公告日逐日区间更新 */
    private fun SyncTaskType.byAnnouncementRange(): Boolean =
        this == SyncTaskType.SHAREHOLDER_TOTAL || this == SyncTaskType.SHARE_OUT_BONUS

    /**
     * 三张财务报表（利润表 / 资产负债表 / 现金流量表）：仍按股票逐只展开（一只股票一条明细），
     * 但每条明细都带上任务级时间窗口（startDate / endDate），执行时原样透传给上游：
     * - 利润表：窗口是**报告期**区间；
     * - 资产负债表 / 现金流量表：窗口是**公告日**区间。
     *
     * 窗口统一经 [resolveWindow] 解析：不传默认 20150101~今天，晚于今天按今天截断；
     * data_start_date / data_end_date 即窗口起止，整任务 SUCCESS 时水位 cursor_date 推进到窗口止日。
     */
    private fun buildStatementPlan(type: SyncTaskType, startRaw: String, endRaw: String): TaskPlan {
        val (start, end) = resolveWindow(startRaw, endRaw)
        val compactStart = start.format(COMPACT_DATE)
        val compactEnd = end.format(COMPACT_DATE)
        val codes = requireStockCodes(type)
        val details = codes.map { code ->
            detail(
                bizKey = "TS:$code",
                bizDate = null,
                tsCode = code,
                paramsJson = jsonOf(
                    linkedMapOf(
                        "tsCode" to code,
                        "startDate" to compactStart,
                        "endDate" to compactEnd
                    )
                )
            )
        }
        return TaskPlan(
            dataStartDate = start,
            dataEndDate = end,
            paramsJson = jsonOf(
                linkedMapOf(
                    "scope" to SCOPE_ALL_VALUE,
                    "stockCount" to codes.size,
                    "startDate" to compactStart,
                    "endDate" to compactEnd
                )
            ),
            details = details
        )
    }

    /** 读取股票名单（stock_code_name_v2）；空表时拒绝创建并提示先跑 STOCK_BASIC */
    private fun requireStockCodes(type: SyncTaskType): List<String> {
        val codes = stockCodeNameMapper.selectAllTsCodes()
        if (codes.isEmpty()) {
            throw BizException.localDbError(
                "股票列表（stock_code_name_v2）为空，无法展开 ${type.label} 同步明细；" +
                    "请先创建并执行 STOCK_BASIC（股票基础信息）任务同步股票列表"
            )
        }
        return codes
    }

    private fun detail(bizKey: String, bizDate: LocalDate?, tsCode: String?, paramsJson: String) =
        SyncTaskDetailEntity(
            bizKey = bizKey,
            tsCode = tsCode,
            bizDate = bizDate,
            paramsJson = paramsJson,
            status = SyncTaskDetailStatus.PENDING.name
        )

    /**
     * 解析时间窗口：不传 start 默认 20150101，不传 end 默认今天；end 晚于今天按今天截断。
     * YYYYMMDD 定长纯数字，字典序即时间序，直接用 LocalDate 比较。
     */
    private fun resolveWindow(startRaw: String, endRaw: String): Pair<LocalDate, LocalDate> {
        val today = LocalDate.now()
        val start = if (startRaw.isEmpty()) LocalDate.parse(DEFAULT_START_DATE, COMPACT_DATE)
        else parseCompactDate(startRaw, "startDate")
        val requestedEnd = if (endRaw.isEmpty()) today else parseCompactDate(endRaw, "endDate")
        val end = if (requestedEnd.isAfter(today)) today else requestedEnd
        if (start.isAfter(end)) {
            val clampNote = if (requestedEnd.isAfter(today)) {
                "（endDate=${requestedEnd.format(COMPACT_DATE)} 晚于今天，已按今天 ${today.format(COMPACT_DATE)} 截断）"
            } else ""
            throw BizException.badRequest(
                "startDate(${start.format(COMPACT_DATE)}) 不能晚于 endDate(${end.format(COMPACT_DATE)})$clampNote"
            )
        }
        return start to end
    }

    private fun parseCompactDate(raw: String, label: String): LocalDate {
        if (raw.length != 8 || !raw.all { it.isDigit() }) {
            throw BizException.badRequest("$label 格式不正确，请传 YYYYMMDD，例如 20150101")
        }
        return try {
            LocalDate.parse(raw, COMPACT_DATE)
        } catch (e: DateTimeParseException) {
            throw BizException.badRequest("$label 不是合法日期：$raw（应为 YYYYMMDD，例如 20150101）")
        }
    }

    private fun quarterEndsBetween(start: LocalDate, end: LocalDate): List<LocalDate> {
        val result = mutableListOf<LocalDate>()
        var year = start.year
        while (year <= end.year) {
            for (month in QUARTER_MONTHS) {
                val quarterEnd = YearMonth.of(year, month).atEndOfMonth()
                if (!quarterEnd.isBefore(start) && !quarterEnd.isAfter(end)) result += quarterEnd
            }
            year++
        }
        return result
    }

    // =========================================================================
    // 后台执行（executor 中运行；runTask 占 1 线程 + concurrency 个 worker）
    // =========================================================================

    /**
     * 后台主循环：提交 concurrency 个 worker 抢单执行 PENDING 明细 → 等全部退出 → 收尾。
     *
     * 并发模型（[SyncTaskProperties.concurrency]，默认 1 = 原来的串行）：
     *   - 待办明细分发到共享队列（ConcurrentLinkedQueue），worker 各自 poll 抢占；
     *   - claimDetail 带 `AND status='PENDING'` 条件更新，同一条只有一个 worker 能领到；
     *   - 用 CountDownLatch 等全部 worker 退出后才 finalizeRun —— 否则收尾时还有 worker 在跑，
     *     remaining>0 会把任务误判成 PAUSED；
     *   - 单条明细失败绝不中断整轮：一条失败只把那条记为 FAILED，继续跑下一条。
     */
    private fun runTask(taskId: Long, intervalMs: Long) {
        val task = try {
            taskMapper.selectById(taskId)
        } catch (e: Exception) {
            log.error("同步任务执行前读取失败 taskId={}", taskId, e)
            releaseActive(taskId)
            return
        }
        if (task == null) {
            log.error("同步任务不存在，无法执行 taskId={}", taskId)
            releaseActive(taskId)
            return
        }
        try {
            val type = SyncTaskType.parse(task.taskType)
            val concurrency = resolveConcurrency()
            val pending = detailMapper.selectByTaskIdAndStatus(taskId, SyncTaskDetailStatus.PENDING.name)
            log.info(
                "同步任务开始执行 taskNo={} name={} type={} 待执行明细={} 并发={} 间隔={}ms",
                task.taskNo, task.taskName, task.taskType, pending.size, concurrency, intervalMs
            )

            val queue = ConcurrentLinkedQueue(pending)
            val processed = AtomicInteger(0)
            val workerLatch = CountDownLatch(concurrency)
            var submitted = 0
            try {
                repeat(concurrency) {
                    executor.execute {
                        runWorker(type, taskId, task.taskNo, queue, pending.size, intervalMs, processed, workerLatch)
                    }
                    submitted++
                }
            } finally {
                // 提交中途被拒（池满）时补齐计数，保证 await 一定能返回；正常路径提交满，循环 0 次
                repeat(concurrency - submitted) { workerLatch.countDown() }
            }
            // 必须等所有 worker 结束再收尾
            workerLatch.await()
            finalizeRun(taskId, task.taskNo)
        } catch (e: Exception) {
            val msg = truncate(errorMessageOf(e))
            log.error("同步任务执行异常 taskNo={} msg={}", task.taskNo, msg, e)
            runCatching { markInterrupted(taskId, msg) }
                .onFailure { log.error("异常后更新任务状态失败 taskNo={}（任务可能停在 RUNNING，可再次 start 续跑）", task.taskNo, it) }
        } finally {
            releaseActive(taskId)
        }
    }

    /**
     * worker：从共享队列抢明细，跑到队列空 / 收到暂停为止。
     * 自己负责在 finally 里 countDown，异常绝不能把 latch 留成未归零。
     */
    private fun runWorker(
        type: SyncTaskType,
        taskId: Long,
        taskNo: String,
        queue: ConcurrentLinkedQueue<SyncTaskDetailEntity>,
        total: Int,
        intervalMs: Long,
        processed: AtomicInteger,
        latch: CountDownLatch
    ) {
        try {
            while (!stopRequested) {
                val detail = queue.poll() ?: break
                processDetail(type, taskId, taskNo, detail, total, processed)
                if (stopRequested) break
                if (queue.isEmpty()) break
                if (!sleepBetweenDetails(intervalMs)) break
            }
        } catch (e: Exception) {
            log.error("同步任务 worker 异常 taskNo={}", taskNo, e)
        } finally {
            latch.countDown()
        }
    }

    /**
     * 处理一条明细：claim → 调上游并落库 → 写终态 + 累加进度。
     *
     * 并发安全：claimDetail 条件更新（只有 PENDING→RUNNING 成功的那次才继续）、
     * finishDetail 按 id 更新、addProgress 是 SQL 自增，多条 worker 同时调不会互相覆盖。
     */
    private fun processDetail(
        type: SyncTaskType,
        taskId: Long,
        taskNo: String,
        detail: SyncTaskDetailEntity,
        total: Int,
        processed: AtomicInteger
    ) {
        val detailId = detail.id ?: return
        if (detailMapper.claimDetail(detailId, nowToSecond()) == 0) {
            log.warn(
                "同步任务明细领取失败（状态已不是 PENDING），跳过 taskNo={} detailId={} bizKey={}",
                taskNo, detailId, detail.bizKey
            )
            return
        }

        val startMs = System.currentTimeMillis()
        try {
            val result = executeDetail(type, detail)
            val cost = System.currentTimeMillis() - startMs
            // 整表快照类（股票基础信息 / 申万行业）返回空列表必然是异常（上游抽风），
            // 不能当 EMPTY 成功结束，否则空快照会被当成同步成功
            if (type in FULL_SNAPSHOT_TYPES && result.total == 0) {
                throw BizException.upstreamError("上游返回空${type.label}数据，本次没有写入任何数据")
            }
            val detailStatus = if (result.total == 0) {
                SyncTaskDetailStatus.EMPTY
            } else {
                SyncTaskDetailStatus.SUCCESS
            }
            detailMapper.finishDetail(
                id = detailId,
                status = detailStatus.name,
                totalRows = result.total,
                savedRows = result.saved,
                skippedRows = result.skipped,
                costMs = cost,
                errorMsg = null,
                finishedAt = nowToSecond()
            )
            taskMapper.addProgress(
                id = taskId,
                successDelta = if (detailStatus == SyncTaskDetailStatus.SUCCESS) 1 else 0,
                emptyDelta = if (detailStatus == SyncTaskDetailStatus.EMPTY) 1 else 0,
                failedDelta = 0,
                totalRowsDelta = result.total.toLong(),
                savedRowsDelta = result.saved.toLong(),
                skippedRowsDelta = result.skipped.toLong()
            )
        } catch (e: Exception) {
            val cost = System.currentTimeMillis() - startMs
            val msg = truncate(errorMessageOf(e))
            runCatching {
                detailMapper.finishDetail(
                    id = detailId,
                    status = SyncTaskDetailStatus.FAILED.name,
                    totalRows = 0,
                    savedRows = 0,
                    skippedRows = 0,
                    costMs = cost,
                    errorMsg = msg,
                    finishedAt = nowToSecond()
                )
            }.onFailure { log.error("写失败明细状态出错 taskNo={} detailId={}", taskNo, detailId, it) }
            runCatching {
                taskMapper.addProgress(
                    id = taskId,
                    successDelta = 0, emptyDelta = 0, failedDelta = 1,
                    totalRowsDelta = 0, savedRowsDelta = 0, skippedRowsDelta = 0
                )
            }
            log.warn(
                "同步任务明细失败 taskNo={} bizKey={} cost={}ms msg={}",
                taskNo, detail.bizKey, cost, msg, e
            )
        }

        val done = processed.incrementAndGet()
        if (done % PROGRESS_LOG_EVERY == 0) {
            log.info("同步任务进展 taskNo={} 已处理 {}/{}", taskNo, done, total)
        }
    }

    /** 按明细的入参快照（params_json）调对应 v2 单次同步 service */
    private fun executeDetail(type: SyncTaskType, detail: SyncTaskDetailEntity): SyncResult {
        val params = parseParams(detail.paramsJson)
        return when (type) {
            SyncTaskType.STOCK_BASIC -> stockCodeNameSyncService.syncStockList()

            // 申万行业：1 条明细 ALL 内依次同步分类树 + 当前成分股（各自整表替换，不推进水位）
            SyncTaskType.INDUSTRY -> industrySyncService.syncIndustryAll()

            SyncTaskType.PRICE_DAILY -> stockPriceSyncService.syncStockPrice(
                tsCode = null,
                tradeDate = requiredParam(params, "tradeDate", detail),
                startDate = null,
                endDate = null
            )

            SyncTaskType.FINANCIAL_INDICATOR -> stockIndicatorSyncService.syncStockIndicator(
                period = requiredParam(params, "period", detail),
                startDate = null,
                endDate = null,
                annDate = null,
                tsCode = null
            )

            // 股东户数 / 分红送股明细有两种形态：
            //   · 全量：params = {tsCode}，按股票拉全历史；
            //   · 公告日区间更新：params = {annDate}（分红另有 {impAnnDate} 通道），按单日公告拉全市场。
            SyncTaskType.SHAREHOLDER_TOTAL -> {
                val tsCode = optionalParam(params, "tsCode")
                val annDate = optionalParam(params, "annDate")
                if (tsCode == null && annDate == null) {
                    throw BizException.badRequest("股东户数明细缺少 tsCode / annDate 入参（detailId=${detail.id}）")
                }
                shareholderTotalSyncService.syncShareholderTotal(
                    tsCode = tsCode,
                    annDate = annDate,
                    enddate = null,
                    startDate = null,
                    endDate = null
                )
            }

            SyncTaskType.SHARE_OUT_BONUS -> {
                val tsCode = optionalParam(params, "tsCode")
                val annDate = optionalParam(params, "annDate")
                val impAnnDate = optionalParam(params, "impAnnDate")
                if (tsCode == null && annDate == null && impAnnDate == null) {
                    throw BizException.badRequest("分红送股明细缺少 tsCode / annDate / impAnnDate 入参（detailId=${detail.id}）")
                }
                shareOutBonusSyncService.syncShareOutBonus(
                    tsCode = tsCode,
                    annDate = annDate,
                    recordDate = null,
                    exDate = null,
                    impAnnDate = impAnnDate,
                    divProc = null
                )
            }

            // 利润表 / 现金流量表是期间累计数，合并报表（1）与单季合并（2）两种口径都拉，按幂等键一起落库；
            // 资产负债表是时点余额表，不存在累计/单季之分，只调一次（不传 reportType，上游默认只回合并报表 1）
            SyncTaskType.INCOME_STATEMENT -> {
                val tsCode = requiredParam(params, "tsCode", detail)
                val startDate = optionalParam(params, "startDate")
                val endDate = optionalParam(params, "endDate")
                syncStatementAllReportTypes(type) { reportType ->
                    incomeStatementSyncService.syncIncomeStatement(
                        tsCode = tsCode,
                        startDate = startDate,
                        endDate = endDate,
                        reportType = reportType
                    )
                }
            }

            SyncTaskType.BALANCE_SHEET -> {
                val tsCode = requiredParam(params, "tsCode", detail)
                val startDate = optionalParam(params, "startDate")
                val endDate = optionalParam(params, "endDate")
                balanceSheetSyncService.syncBalanceSheet(
                    tsCode = tsCode,
                    startDate = startDate,
                    endDate = endDate
                )
            }

            SyncTaskType.CASHFLOW_STATEMENT -> {
                val tsCode = requiredParam(params, "tsCode", detail)
                val startDate = optionalParam(params, "startDate")
                val endDate = optionalParam(params, "endDate")
                syncStatementAllReportTypes(type) { reportType ->
                    cashflowStatementSyncService.syncCashflowStatement(
                        tsCode = tsCode,
                        startDate = startDate,
                        endDate = endDate,
                        reportType = reportType
                    )
                }
            }

            // 衍生指标：纯本地按报告期重算，明细只有 {period}，不调上游
            SyncTaskType.DERIVED_METRIC -> derivedMetricSyncService.syncDividendMetrics(
                requiredParam(params, "period", detail)
            )
        }
    }

    /**
     * 利润表 / 现金流量表按两种报表口径依次同步（1 合并报表 / 2 单季合并），再合并为一条明细结果。
     * （资产负债表是时点余额表，不走这里，只同步一次。）
     *
     * 上游不传 report_type 时默认只回合并报表，所以两种都必须显式传；两边按 (ts_code, end_date, report_type)
     * 幂等落库互不覆盖。任意一次失败直接抛出，整条明细记失败，重跑时会重新同步两种口径。
     */
    private fun syncStatementAllReportTypes(type: SyncTaskType, sync: (String) -> SyncResult): SyncResult {
        val results = STATEMENT_REPORT_TYPES.map { reportType ->
            log.info("报表同步 taskType={} reportType={}", type.name, reportType)
            sync(reportType)
        }
        return results.reduce { acc, item ->
            SyncResult(
                total = acc.total + item.total,
                saved = acc.saved + item.saved,
                skipped = acc.skipped + item.skipped,
                batches = acc.batches + item.batches,
                costMs = acc.costMs + item.costMs
            )
        }
    }

    /**
     * 收尾：重算计数 → 判定终态/暂停 → 成功时推进水位线（同一本地事务，内部没有 HTTP）。
     *
     * remaining = 还有 PENDING 或卡在 RUNNING 的明细；>0 说明是暂停/中断，置 PAUSED 保留进度；
     * =0 才按 failed_count 判 SUCCESS / PARTIAL_SUCCESS / FAILED。
     */
    private fun finalizeRun(taskId: Long, taskNo: String) {
        val remaining = detailMapper.countByTaskIdAndStatus(taskId, SyncTaskDetailStatus.PENDING.name) +
            detailMapper.countByTaskIdAndStatus(taskId, SyncTaskDetailStatus.RUNNING.name)
        tx.executeWithoutResult {
            taskMapper.recomputeCounters(taskId)
            val latest = taskMapper.selectById(taskId)
            if (latest != null) {
                if (remaining > 0) {
                    taskMapper.markFinished(taskId, SyncTaskStatus.PAUSED.name, null, null)
                } else {
                    val finalStatus = when {
                        latest.failedCount == 0 -> SyncTaskStatus.SUCCESS
                        latest.successCount + latest.emptyCount > 0 -> SyncTaskStatus.PARTIAL_SUCCESS
                        else -> SyncTaskStatus.FAILED
                    }
                    val errorMsg = if (finalStatus == SyncTaskStatus.SUCCESS) {
                        null
                    } else {
                        "有 ${latest.failedCount} 条明细失败（任务号 ${latest.taskNo}），" +
                            "可查询失败明细并调用 retry 重置失败明细后重新开始"
                    }
                    taskMapper.markFinished(taskId, finalStatus.name, nowToSecond(), errorMsg)
                    if (finalStatus == SyncTaskStatus.SUCCESS) {
                        try {
                            advanceCheckpoint(latest)
                        } catch (e: Exception) {
                            // 数据已全部同步成功；水位推进失败单独记 ERROR，不把任务反判为失败
                            log.error("推进同步检查点失败 taskNo={}（任务本身已成功，水位未推进）", latest.taskNo, e)
                        }
                    }
                }
            }
        }
        val latest = taskMapper.selectById(taskId)
        log.info(
            "同步任务收尾 taskNo={} status={} 成功={} 空={} 失败={} 待执行={}",
            taskNo, latest?.status ?: "-", latest?.successCount ?: 0,
            latest?.emptyCount ?: 0, latest?.failedCount ?: 0, remaining
        )
    }

    /**
     * 执行线程抛出未预期异常（如 DB 抖动）时的兜底：
     * 还有待执行明细 → PAUSED + 错误信息（可再次 start 续跑）；已无待执行 → FAILED。
     */
    private fun markInterrupted(taskId: Long, msg: String) {
        val remaining = runCatching {
            detailMapper.countByTaskIdAndStatus(taskId, SyncTaskDetailStatus.PENDING.name) +
                detailMapper.countByTaskIdAndStatus(taskId, SyncTaskDetailStatus.RUNNING.name)
        }.getOrDefault(1)
        tx.executeWithoutResult {
            runCatching { taskMapper.recomputeCounters(taskId) }
            if (remaining > 0) {
                taskMapper.markFinished(
                    taskId, SyncTaskStatus.PAUSED.name, null,
                    truncate("任务异常中断：$msg（可重新 start 续跑）")
                )
            } else {
                taskMapper.markFinished(
                    taskId, SyncTaskStatus.FAILED.name, nowToSecond(),
                    truncate("任务执行异常：$msg")
                )
            }
        }
    }

    /**
     * 只有任务整体 SUCCESS 才推进水位线；cursor_date 目标值为任务的 data_end_date。
     * 每日指标是区间止日，关键指标是最后报告期末，三张报表是任务窗口的结束日期（endDate，晚于今天已截断）；
     * 股东户数 / 分红送股：全量（不传日期、按股票逐只）时 data_end_date 记为创建当天，
     * 按公告日区间更新时 data_end_date 为窗口止日；两种模式 cursorName 都是 ANN_DATE。
     * 申万行业是一次性全量快照（每次都是整表替换，不依赖水位），走 else 分支直接返回、不写 checkpoint。
     */
    private fun advanceCheckpoint(task: SyncTaskEntity) {
        if (task.advanceCheckpoint != 1) return
        val cursorDate = task.dataEndDate ?: return
        val cursorName = when (task.taskType) {
            SyncTaskType.STOCK_BASIC.name -> "SNAPSHOT"
            SyncTaskType.PRICE_DAILY.name -> "TRADE_DATE"
            SyncTaskType.FINANCIAL_INDICATOR.name -> "END_DATE"
            SyncTaskType.INCOME_STATEMENT.name -> "END_DATE"
            SyncTaskType.SHAREHOLDER_TOTAL.name, SyncTaskType.SHARE_OUT_BONUS.name,
            SyncTaskType.BALANCE_SHEET.name, SyncTaskType.CASHFLOW_STATEMENT.name -> "ANN_DATE"
            else -> return
        }
        val taskId = task.id ?: return
        checkpointMapper.upsert(task.taskType, SCOPE_GLOBAL, cursorName, cursorDate, nowToSecond(), taskId)
        log.info(
            "推进同步检查点 dataType={} scope={} cursorName={} cursorDate={} taskNo={}",
            task.taskType, SCOPE_GLOBAL, cursorName, cursorDate, task.taskNo
        )
    }

    /**
     * 两条明细之间的等待。返回 false = 等待期间收到暂停/线程被中断，应结束本轮。
     * 按 500ms 切片检查暂停标志，避免设了 60s 间隔后点暂停要等满一分钟。
     */
    private fun sleepBetweenDetails(totalMs: Long): Boolean {
        if (totalMs <= 0) return !stopRequested
        var remaining = totalMs
        while (remaining > 0) {
            if (stopRequested) return false
            val slice = minOf(remaining, SLEEP_SLICE_MS)
            try {
                Thread.sleep(slice)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                log.info("同步任务等待间隔时被中断，结束本轮")
                return false
            }
            remaining -= slice
        }
        return !stopRequested
    }

    /** 收尾释放占位：先清标志再释放 activeTaskId，避免下一轮 start 抢到旧的 stopRequested */
    private fun releaseActive(taskId: Long) {
        synchronized(lifecycleLock) {
            if (activeTaskId == taskId) {
                activeTaskId = null
                stopRequested = false
            }
        }
    }

    // =========================================================================
    // 辅助：校验 / 参数 / 转换
    // =========================================================================

    private fun ensureTablesReady() {
        val missing = dbTableProbeService.missingTables(TASK_TABLE_NAMES)
        if (missing.isNotEmpty()) {
            throw BizException.localDbError(
                "缺少任务表 ${missing.joinToString("、")}，请先执行 建表sql/stock.sql（已存在的表是空操作，可整份重跑）"
            )
        }
    }

    private fun requireTaskName(raw: String?): String {
        val name = raw?.trim().orEmpty()
        if (name.isEmpty()) throw BizException.badRequest("任务名称 taskName 不能为空")
        if (name.length > TASK_NAME_MAX) {
            throw BizException.badRequest("任务名称不能超过 $TASK_NAME_MAX 个字符（当前 ${name.length}）")
        }
        return name
    }

    private fun requireTask(taskNo: String?): SyncTaskEntity {
        val no = taskNo?.trim().orEmpty()
        if (no.isEmpty()) throw BizException.badRequest("任务号 taskNo 不能为空")
        return taskMapper.selectByTaskNo(no)
            ?: throw BizException(ErrorCode.NOT_FOUND.code, "任务不存在：$no")
    }

    private fun resolveIntervalMs(): Long {
        val seconds = properties.intervalSeconds
        if (seconds < 0 || seconds > MAX_INTERVAL_SECONDS) {
            throw BizException.systemError(
                "配置 stock.sync.task.interval-seconds 必须在 0~$MAX_INTERVAL_SECONDS 之间（当前=$seconds）"
            )
        }
        return seconds * 1000L
    }

    /** 读取并校验任务内明细并发数（1..MAX_CONCURRENCY）；非法配置直接报错，不静默降级 */
    private fun resolveConcurrency(): Int {
        val value = properties.concurrency
        if (value < 1 || value > SyncTaskProperties.MAX_CONCURRENCY) {
            throw BizException.systemError(
                "配置 stock.sync.task.concurrency 必须在 1~${SyncTaskProperties.MAX_CONCURRENCY} 之间（当前=$value）"
            )
        }
        return value
    }

    private fun newTaskNo(type: SyncTaskType): String {
        val prefix = when (type) {
            SyncTaskType.STOCK_BASIC -> "STK"
            SyncTaskType.PRICE_DAILY -> "PRC"
            SyncTaskType.FINANCIAL_INDICATOR -> "IND"
            SyncTaskType.SHAREHOLDER_TOTAL -> "HLD"
            SyncTaskType.SHARE_OUT_BONUS -> "DIV"
            SyncTaskType.INCOME_STATEMENT -> "INC"
            SyncTaskType.BALANCE_SHEET -> "BAL"
            SyncTaskType.CASHFLOW_STATEMENT -> "CSF"
            SyncTaskType.INDUSTRY -> "SWI"
            SyncTaskType.DERIVED_METRIC -> "DRV"
        }
        repeat(TASK_NO_RETRY) {
            val ts = LocalDateTime.now().format(TASK_NO_TIME)
            val rand = String.format("%04X", ThreadLocalRandom.current().nextInt(0x10000))
            val candidate = "$prefix$ts-$rand"
            if (taskMapper.selectByTaskNo(candidate) == null) return candidate
        }
        throw BizException.systemError("生成任务号失败，请稍后重试")
    }

    private fun parseParams(paramsJson: String?): Map<String, Any?> {
        val text = paramsJson?.trim().orEmpty()
        if (text.isEmpty()) return emptyMap()
        return try {
            objectMapper.readValue(text, object : TypeReference<Map<String, Any?>>() {})
        } catch (e: Exception) {
            throw BizException.systemError("明细入参快照不是合法 JSON：$text", e)
        }
    }

    private fun requiredParam(params: Map<String, Any?>, name: String, detail: SyncTaskDetailEntity): String {
        val value = params[name]?.toString()?.trim().orEmpty()
        if (value.isEmpty()) {
            throw BizException.systemError("明细缺少必需参数 $name（bizKey=${detail.bizKey}）")
        }
        return value
    }

    /** 可选参数：缺失或空白返回 null（用于兼容升级前创建、明细里没有时间窗口的旧任务） */
    private fun optionalParam(params: Map<String, Any?>, name: String): String? =
        params[name]?.toString()?.trim()?.takeIf { it.isNotEmpty() }

    private fun jsonOf(params: Map<String, Any?>): String = objectMapper.writeValueAsString(params)

    private fun windowParams(start: LocalDate, end: LocalDate): String =
        jsonOf(linkedMapOf("startDate" to start.format(COMPACT_DATE), "endDate" to end.format(COMPACT_DATE)))

    private fun toSnapshot(entity: SyncTaskEntity, pausePending: Boolean = false): SyncTaskSnapshot {
        val label = SyncTaskType.values().firstOrNull { it.name == entity.taskType }?.label ?: entity.taskType
        val pending = (entity.detailCount - entity.successCount - entity.emptyCount - entity.failedCount)
            .coerceAtLeast(0)
        return SyncTaskSnapshot(
            id = entity.id ?: 0L,
            taskNo = entity.taskNo,
            taskName = entity.taskName,
            taskType = entity.taskType,
            taskTypeLabel = label,
            syncMode = entity.syncMode,
            status = entity.status,
            dataStartDate = entity.dataStartDate?.toString(),
            dataEndDate = entity.dataEndDate?.toString(),
            detailCount = entity.detailCount,
            successCount = entity.successCount,
            emptyCount = entity.emptyCount,
            failedCount = entity.failedCount,
            pendingCount = pending,
            totalRows = entity.totalRows,
            savedRows = entity.savedRows,
            skippedRows = entity.skippedRows,
            attemptCount = entity.attemptCount,
            pausePending = pausePending,
            retryOfTaskId = entity.retryOfTaskId,
            errorMsg = entity.errorMsg,
            startedAt = entity.startedAt?.format(TIME_FORMAT),
            finishedAt = entity.finishedAt?.format(TIME_FORMAT),
            createdAt = entity.createdAt?.format(TIME_FORMAT),
            updatedAt = entity.updatedAt?.format(TIME_FORMAT)
        )
    }

    private fun toFailedItem(entity: SyncTaskDetailEntity): SyncTaskFailedDetailItem =
        SyncTaskFailedDetailItem(
            id = entity.id ?: 0L,
            bizKey = entity.bizKey,
            tsCode = entity.tsCode,
            bizDate = entity.bizDate?.toString(),
            paramsJson = entity.paramsJson,
            attemptCount = entity.attemptCount,
            errorMsg = entity.errorMsg,
            startedAt = entity.startedAt?.format(TIME_FORMAT),
            finishedAt = entity.finishedAt?.format(TIME_FORMAT),
            costMs = entity.costMs
        )

    private fun nowToSecond(): LocalDateTime = LocalDateTime.now().withNano(0)

    private fun errorMessageOf(e: Exception): String =
        ((e as? BizException)?.message ?: e.message ?: e.javaClass.simpleName).ifBlank { "未知错误" }

    /** error_msg 列宽 500，超长截断，避免写库报 data too long */
    private fun truncate(msg: String): String =
        if (msg.length <= ERROR_MSG_MAX) msg else msg.substring(0, ERROR_MSG_MAX - 3) + "..."

    private companion object {
        val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        val COMPACT_DATE: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE
        val TASK_NO_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
        val QUARTER_MONTHS = intArrayOf(3, 6, 9, 12)

        val TASK_TABLE_NAMES = listOf("sync_task_v2", "sync_task_detail_v2", "sync_checkpoint_v2")

        /**
         * 整表快照类任务：一次上游调用拉全市场快照、1 条明细 ALL、不接收日期、不推进水位。
         * 这类任务上游返回 0 行必然是异常（按 FAILED 记），不能当 EMPTY 成功结束。
         */
        val FULL_SNAPSHOT_TYPES = setOf(
            SyncTaskType.STOCK_BASIC,
            SyncTaskType.INDUSTRY
        )

        /** 利润表 / 现金流量表同步的两种口径：1 合并报表 / 2 单季合并（资产负债表不区分口径，不走双口径） */
        val STATEMENT_REPORT_TYPES = listOf("1", "2")

        const val DEFAULT_START_DATE = "20150101"
        const val SYNC_MODE_FULL = "FULL"
        /** 股东户数 / 分红送股传了 startDate/endDate：按公告日逐日展开的区间更新 */
        const val SYNC_MODE_RANGE = "RANGE"
        const val SCOPE_ALL_VALUE = "ALL"
        const val SCOPE_GLOBAL = "ALL"

        const val DETAIL_INSERT_BATCH = 500
        const val ERROR_MSG_MAX = 500
        const val TASK_NAME_MAX = 128
        const val TASK_NO_RETRY = 5
        const val PROGRESS_LOG_EVERY = 50
        const val SLEEP_SLICE_MS = 500L
        const val MAX_INTERVAL_SECONDS = 600
        const val DEFAULT_PAGE_SIZE = 20
        const val MAX_PAGE_SIZE = 200
        const val DEFAULT_LIST_SIZE = 20
        const val MAX_LIST_SIZE = 100
    }
}
