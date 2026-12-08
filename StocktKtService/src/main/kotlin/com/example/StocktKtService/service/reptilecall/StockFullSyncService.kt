package com.example.StocktKtService.service.reptilecall

import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecall.AsyncSigleStockFullDataResult
import com.example.StocktKtService.model.reptilecall.AsyncSigleStockFullDataSubResult
import com.example.StocktKtService.model.reptilecall.StockSyncTaskStatusResult
import com.example.StocktKtService.model.reptilecall.StockSyncTaskType
import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.mybatis.entity.reptilecall.StockSyncTaskEntity
import com.example.StocktKtService.mybatis.mapper.reptilecall.StockSyncTaskMapper
import org.springframework.stereotype.Service
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.regex.Pattern

/**
 * 单只股票的全量同步编排：把「股东户数 / 历史分红 / 关键指标 / 日线行情」串起来跑一遍。
 *
 * 四个刻意的设计：
 *
 * 1. **只编排，不实现**。本类不碰 mapper（除了账本）、不碰 akshareClient，
 *    脏活全在 StockDataSyncService / StockPriceHistoryService 里。
 *    将来这些方法换成异步/并发，这里不用改。
 *
 * 2. **部分成功是正常结果，不是异常**。每块单独 try/catch，一块失败不影响其他块，
 *    失败原因进 items 返回给调用方。整只股票不因为一块失败就 500
 *    （那会让调用方误以为「什么都没做」）。失败的那块调对应单接口补数即可。
 *
 * 3. **没有数据库事务，也不需要**。各块写互不相关的表，各自按唯一键幂等 upsert；
 *    方法体里有读超时 20s 的 HTTP 调用，包事务等于占住一个 Hikari 连接十几秒
 *    （池子只有 10 个），这是明确的反模式。回滚在这里也没有业务意义：
 *    部分新数据比全部旧数据更有价值，且幂等可重跑。
 *
 * 4. **账本是逐块写的，不是最后统一写**。每块开始写 RUNNING、结束写终态。
 *    若最后才写一次，请求被网关超时掐断时账本里什么都没有，
 *    调用方看到 504 却不知道数据到底写没写进去。
 *
 * 扩展方式（显式列表）：新增一块任务 = ①在 StockSyncTaskType 加枚举；
 * ②有一个 `(String) -> SyncResult` 的方法（签名不一致就包一层 lambda）；
 * ③在下面的 taskSpecs 里加一行。Controller 和返回结构都不用动。
 */
@Service
class StockFullSyncService(
    private val stockDataSyncService: StockDataSyncService,
    private val stockPriceHistoryService: StockPriceHistoryService,
    private val stockSyncTaskMapper: StockSyncTaskMapper,
    private val dbTableProbeService: DbTableProbeService,
    private val fullSyncGuard: StockFullSyncGuard
) {

    private val log = logger()

    /**
     * 任务清单：显式声明，一眼看全「全量同步到底做了哪几件事」。
     *
     * 顺序有意义 —— 按上游耗时从短到长排，股东户数/分红只有几十行，
     * 关键指标约 1200 行，日线行情约 2800 行。前面的先出结果，日志里能更早看到进展。
     */
    private val taskSpecs: List<TaskSpec> = listOf(
        TaskSpec(StockSyncTaskType.SHAREHOLDER_TOTAL, stockDataSyncService::syncShareholderTotal),
        TaskSpec(StockSyncTaskType.SHARE_OUT_BONUS, stockDataSyncService::syncShareOutBonus),
        TaskSpec(StockSyncTaskType.FINANCIAL_INDICATOR, stockDataSyncService::syncStockIndicator),
        // 日线：fetchHistory 是 4 入参（symbol/startDate/endDate/adjust），
        // TaskSpec 只给 code，所以在这里固定成「日期由库内水位线决定、不复权」这一种最常用口径。
        // 该方法自带的增量语义正好是我们要的：库里没有就从 2015-01-01 拉，有就从最近一次续拉，
        // 已覆盖到今天就一个上游请求都不发（第二轮起几乎零成本）。
        TaskSpec(StockSyncTaskType.PRICE_DAILY) { code ->
            stockPriceHistoryService.fetchHistory(code, null, null, "")
        }
    )

    /**
     * 整股级互斥由 [StockFullSyncGuard] 维护：同一只股票的全量同步不并发执行，
     * 避免同一批数据被爬两遍。
     *
     * 抽到 guard 里的原因：下游 StockDataSyncService 的单任务接口也要读这个状态——
     * 「这只股票正在全量同步」时，同 code 的单任务调用必须直接拒绝（不执行、返回提示），
     * 而不是抢着去调上游。而它又依赖 StockDataSyncService，放在本类里会形成循环依赖。
     *
     * **仍然存在的下游限制**：StockDataSyncService 里那四个互斥标记是按任务全局的
     * （shareholderSyncing 等），不是按 code。所以「不同股票同时点全量同步」时，
     * 后发起的那只对应块会收到 409 并被记成 FAILED。
     * 这不影响数据正确性（幂等、可单独重跑），只是成功率看起来偏低；
     * 要真正支持跨股票并发，得把下游那几个 AtomicBoolean 改成按 code 的锁。
     *
     * 单实例有效，多实例部署要换成 Redis 分布式锁（与下游是同一个遗留问题）。
     */

    /**
     * 单只股票全量同步。
     *
     * **同步阻塞执行**：各块串行跑完才返回，调用方拿到的 items 就是最终结果。
     * 代价是总耗时等于各块之和（万级数据的股票约 15~40 秒，其中日线首轮补历史要多 2~5 秒），
     * 调用方需确认网关/客户端超时大于这个量级；一旦被掐断，
     * 请以 stock_sync_task 表里的状态为准，不要相信响应体。
     */
    fun syncAll(symbol: String): AsyncSigleStockFullDataResult {
        // 编排层先校验一次：代码非法时不必让各块任务各失败一次、往账本里塞一堆脏记录
        val code = requireCode(symbol)

        if (!fullSyncGuard.tryAcquire(code)) {
            throw BizException.conflict("该股票的全量同步正在执行中，请稍后再试：$code")
        }
        try {
            val start = System.currentTimeMillis()
            val ledgerReady = isLedgerReady()

            // 整段任务清单都跑在「本线程代 code 跑全量同步」的上下文里：
            // 下游单任务接口据此放行（否则它们会看到「本 code 正在全量同步」而 409，
            // 导致全量同步每次都各块全 FAILED）。
            val items = fullSyncGuard.runAsOwner(code) {
                taskSpecs.map { runTask(code, it, ledgerReady) }
            }

            val successTasks = items.count { it.ok }

            // 各块全部成功，才把「这只股票的数据是此刻的」记下来。
            // 若按块更新，会出现「股东户数一直成功、分红一直失败，但排序值永远是新的」——
            // 那只股票的分红就永远等不到重跑，低频调度下等于长期失更。
            if (ledgerReady && successTasks == items.size) {
                markLastSuccessAt(code)
            }

            val cost = System.currentTimeMillis() - start
            log.info(
                "全量同步结束 code={} success={}/{} failed={} cost={}ms ledger={}",
                code, successTasks, items.size, items.size - successTasks, cost, ledgerReady
            )
            return AsyncSigleStockFullDataResult(
                code = code,
                success = successTasks == items.size,
                totalTasks = items.size,
                successTasks = successTasks,
                failedTasks = items.size - successTasks,
                costMs = cost,
                items = items
            )
        } finally {
            fullSyncGuard.release(code)
        }
    }

    /**
     * 查一只股票的同步账本，用于「手动重试前的定损」：哪块 FAILED、哪块停在 RUNNING。
     *
     * 返回空列表有两种可能，都不算失败：从没同步过，或者账本表还没建。
     * 表不存在时只在日志里 warn，不抛异常 —— 查询侧不该因为审计表缺位而 500。
     */
    fun queryTaskStatus(symbol: String): List<StockSyncTaskStatusResult> {
        val code = requireCode(symbol)
        val rows = try {
            stockSyncTaskMapper.selectByCode(code)
        } catch (e: Exception) {
            log.warn("查询同步账本失败 code={}（表 {} 可能未建）", code, LEDGER_TABLE, e)
            return emptyList()
        }
        return rows.map {
            StockSyncTaskStatusResult(
                code = it.code,
                taskType = it.taskType,
                // 枚举里删掉某个任务类型后，历史账本行仍要能查出来，所以用兜底而不是 valueOf
                taskLabel = StockSyncTaskType.values().firstOrNull { t -> t.name == it.taskType }?.label
                    ?: it.taskType,
                status = it.status,
                saved = it.saved,
                skipped = it.skipped,
                batches = it.batches,
                costMs = it.costMs,
                errorMsg = it.errorMsg,
                attemptCount = it.attemptCount,
                startedAt = it.startedAt?.format(TIME_FORMAT),
                finishedAt = it.finishedAt?.format(TIME_FORMAT),
                lastSuccessAt = it.lastSuccessAt?.format(TIME_FORMAT)
            )
        }
    }

    /**
     * 跑单块任务，成功失败都返回一个结果对象，不向上抛。
     *
     * 注意这里会吞掉子服务抛出的 409（该块正被另一个请求占用）：
     * 在全量同步的语义下那是「本块这次没跑成」，不是「整个请求非法」，
     * 记成 FAILED 让调用方稍后补一次即可，不该让其他块白跑。
     */
    private fun runTask(code: String, spec: TaskSpec, ledgerReady: Boolean): AsyncSigleStockFullDataSubResult {
        val startedAt = LocalDateTime.now()
        val start = System.currentTimeMillis()

        // 先落 RUNNING：请求被掐断 / 进程被杀时这行会停在 RUNNING，
        // 这是「本次结果不可信、需要重跑」的唯一可靠信号。
        if (ledgerReady) {
            writeLedger(
                StockSyncTaskEntity(
                    code = code,
                    taskType = spec.type.name,
                    status = STATUS_RUNNING,
                    startedAt = startedAt
                )
            )
        }

        return try {
            val result = spec.action(code)
            val cost = System.currentTimeMillis() - start
            if (ledgerReady) {
                writeLedger(
                    StockSyncTaskEntity(
                        code = code,
                        taskType = spec.type.name,
                        status = STATUS_SUCCESS,
                        saved = result.saved,
                        skipped = result.skipped,
                        batches = result.batches,
                        costMs = cost,
                        startedAt = startedAt,
                        finishedAt = LocalDateTime.now(),
                        // 终态不再累加次数：本次执行已经在写 RUNNING 时计过一次
                        attemptIncrement = 0
                    )
                )
            }
            AsyncSigleStockFullDataSubResult(
                taskType = spec.type.name,
                taskLabel = spec.type.label,
                ok = true,
                result = result,
                costMs = cost
            )
        } catch (e: Exception) {
            val cost = System.currentTimeMillis() - start
            // 只取 BizException 的友好文案；其余异常用原始 message 兜底，
            // 堆栈留在日志里，不塞进响应体（调用方看不懂，还占带宽）
            val errorMsg = truncate((e as? BizException)?.message ?: e.message ?: e.javaClass.simpleName)
            log.warn("全量同步 分块失败 code={} task={} cost={}ms msg={}", code, spec.type.name, cost, errorMsg, e)

            if (ledgerReady) {
                writeLedger(
                    StockSyncTaskEntity(
                        code = code,
                        taskType = spec.type.name,
                        status = STATUS_FAILED,
                        costMs = cost,
                        errorMsg = errorMsg,
                        startedAt = startedAt,
                        finishedAt = LocalDateTime.now(),
                        // 同上：失败也是终态，次数只在写 RUNNING 时累加
                        attemptIncrement = 0
                    )
                )
            }
            AsyncSigleStockFullDataSubResult(
                taskType = spec.type.name,
                taskLabel = spec.type.label,
                ok = false,
                errorMsg = errorMsg,
                costMs = cost
            )
        }
    }

    /**
     * 标记「这只股票的数据是此刻的」，供轮转调度按新鲜度排队。
     *
     * 单独一条 UPDATE 而不是塞进 upsert，是因为 upsert 在写 RUNNING 时也会执行，
     * 顺带这一列会把上次的成功时间清空（详见 mapper 注释）。
     *
     * 写失败不抛：代价只是这只股票下次被当成「数据旧」再跑一遍，幂等无害。
     */
    private fun markLastSuccessAt(code: String) {
        try {
            val rows = stockSyncTaskMapper.updateLastSuccessAt(code, LocalDateTime.now())
            log.debug("标记数据新鲜度 code={} rows={}", code, rows)
        } catch (e: Exception) {
            log.warn("更新 last_success_at 失败 code={}（下次会被当成数据旧重跑，幂等无害）", code, e)
        }
    }

    /**
     * 写账本：失败只记日志，绝不向上抛。
     *
     * 优先级是「业务同步结果 > 审计记录」——账本表没建、写失败、连接抖动，
     * 都不该让已经爬下来的数据白跑一趟。
     */
    private fun writeLedger(entity: StockSyncTaskEntity) {
        try {
            stockSyncTaskMapper.upsert(entity)
        } catch (e: Exception) {
            log.warn("写同步账本失败 code={} task={} status={}", entity.code, entity.taskType, entity.status, e)
        }
    }

    /**
     * 账本表是否就绪。
     *
     * 没建表时降级为「不记账」而不是报错：这只影响可观测性，不影响数据落库。
     * 每次请求探一次（一条 information_schema 查询，几毫秒），
     * 相比 10~30 秒的同步耗时可以忽略，换来的是「建表后无需重启就生效」。
     */
    private fun isLedgerReady(): Boolean = try {
        dbTableProbeService.missingTables(listOf(LEDGER_TABLE)).isEmpty().also { ready ->
            if (!ready) {
                log.warn("表 {} 不存在，本次全量同步跳过写账本（数据落库不受影响），请执行 建表sql/stock.sql", LEDGER_TABLE)
            }
        }
    } catch (e: Exception) {
        log.warn("探测账本表 {} 失败，本次跳过写账本", LEDGER_TABLE, e)
        false
    }

    /**
     * 入参代码归一化，与 StockDataSyncService.requireCode 同一口径（只取 6 位数字）。
     *
     * 这里再校验一次不是冗余：编排层先挡住非法代码，可以避免各块任务各打一次上游、
     * 往账本里塞多行一模一样的 FAILED。
     */
    private fun requireCode(symbol: String): String =
        CODE_PATTERN.matcher(symbol).let { matcher ->
            if (matcher.find()) matcher.group() else
                throw BizException.badRequest("股票代码格式不正确，请传入 6 位数字代码，例如 600519")
        }

    /** 账本 error_msg 列宽 500，超长截断，避免写库直接报 data too long */
    private fun truncate(msg: String): String =
        if (msg.length <= ERROR_MSG_MAX) msg else msg.substring(0, ERROR_MSG_MAX - 3) + "..."

    /**
     * 一块任务的声明：类型 + 执行逻辑。
     *
     * action 只依赖归一化后的 6 位代码，返回 SyncResult，
     * 这样新增任务时不用给编排层加任何参数。
     */
    private class TaskSpec(
        val type: StockSyncTaskType,
        val action: (String) -> SyncResult
    )

    private companion object {
        const val LEDGER_TABLE = "stock_sync_task"
        const val STATUS_RUNNING = "RUNNING"
        const val STATUS_SUCCESS = "SUCCESS"
        const val STATUS_FAILED = "FAILED"

        /** 与 stock_sync_task.error_msg 的列宽保持一致 */
        const val ERROR_MSG_MAX = 500

        /** 账本时间出参格式：走 String 落地，绕开 Jackson 默认的数组式日期序列化 */
        val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        val CODE_PATTERN: Pattern = Pattern.compile("\\d{6}")
    }
}
