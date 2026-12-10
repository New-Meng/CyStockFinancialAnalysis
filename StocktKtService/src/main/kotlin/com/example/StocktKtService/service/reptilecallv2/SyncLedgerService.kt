package com.example.StocktKtService.service.reptilecallv2

import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.exception.ErrorCode
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.model.reptilecallv2.SyncLedgerStatus
import com.example.StocktKtService.model.reptilecallv2.SyncLedgerTaskType
import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockSyncLedgerEntity
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockSyncLedgerMapper
import org.springframework.stereotype.Service
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ThreadLocalRandom

/**
 * v2 同步的**账本 + 重试**统一模板。
 *
 * 四个同步链路（关键指标、股东户数、分红送股、每日指标）都走 [record]，
 * 新增任务只需要：在 [SyncLedgerTaskType] 加一个枚举项、在 service 里包一层 [record]。
 * 不需要改 DDL、mapper、controller —— 这是「方便扩展」的全部成本。
 *
 * 五个刻意的设计：
 *
 * 1. **重试和记账必须在一起**。分开写的话，重试逻辑会散在四个 service 里，
 *    而「重试了几次」这个信息只有记账时才知道；合在一起才能把 attempts 写准确，
 *    也才不会出现「重试成功了但账本记的是第一次失败」这种自相矛盾的记录。
 *
 * 2. **只重试「网络/HTTP 层」的 502，不重试上游业务错**。
 *    v2 把上游所有失败都翻成 502（ErrorCode.UPSTREAM_ERROR），但成因不同：
 *    · 连接拒绝、读超时、上游 5xx → cause 非空，隔 2 秒重试一次大概率能救回来；
 *    · 上游 code != 0（典型是 tushare 限流）→ cause 为 null，重试只会再撞一次限流墙，
 *      还多烧一次 16MB 流量，所以直接判失败。
 *    判据是 `cause != null`，看着取巧，但它是两层异常翻译留下的稳定特征：
 *    AkshareClient 抛业务错时不带 cause，抛网络/HTTP 错时一定带原始异常。
 *
 * 3. **重试放在「期」这一层，不放在 HTTP 这一层**。
 *    一期分 14 批 upsert 且没有事务，若失败发生在第 7 批（DB 抖动），
 *    在 HTTP 层重试救不回来 —— 只有整期重拉重写才能得到完整的一期。
 *    upsert 幂等，整期重来没有副作用，且 saved 记的是最后一次的完整值。
 *
 * 4. **写账本失败绝不影响同步结果**。账本是可观测性，不是业务数据；
 *    因为它写不进去就把一次成功的同步报成失败，是本末倒置。所以全部 runCatching。
 *
 * 5. **一批一个 batch_id**。全量同步的一轮共享一个（由编排层生成后下传），
 *    单次调用自成一批。这样「这一条是全量第几轮里的」和「这一条是手工补的」能区分开，
 *    补数时按 batch_id 一查就知道上一轮到底哪些期失败了。
 */
@Service("syncLedgerServiceV2")
class SyncLedgerService(private val mapper: StockSyncLedgerMapper) {

    private val log = logger()

    /**
     * 执行一次同步并记账，失败按策略重试一次。
     *
     * @param taskType 任务类型
     * @param batchId  批次 id；全量编排传入自己的批次，单次调用传 null 由本方法生成
     * @param taskKey  期号/任务键，用于定位这次同步；为空时归一成 "ALL"
     * @param block    实际同步逻辑，返回 [SyncResult]
     * @return block 的返回值（重试后成功的那一次的返回值）
     * @throws Exception block 最终失败时原样抛出 —— 对外行为与没接账本时完全一致
     */
    fun record(
        taskType: SyncLedgerTaskType,
        batchId: String?,
        taskKey: String?,
        block: () -> SyncResult
    ): SyncResult {
        val batch = batchId?.takeIf { it.isNotBlank() } ?: newBatchId(taskType)
        val key = normalizeKey(taskKey)
        val startedAt = LocalDateTime.now()
        val startMs = System.currentTimeMillis()

        var attempts = 0
        while (true) {
            attempts++
            try {
                val result = block()
                val status = if (result.saved > 0) SyncLedgerStatus.SUCCESS else SyncLedgerStatus.EMPTY
                writeQuietly(
                    StockSyncLedgerEntity(
                        batchId = batch,
                        taskType = taskType.code,
                        taskKey = key,
                        status = status,
                        attempts = attempts,
                        totalRows = result.total,
                        savedRows = result.saved,
                        skippedRows = result.skipped,
                        errorMsg = null,
                        startedAt = startedAt,
                        finishedAt = LocalDateTime.now(),
                        costMs = System.currentTimeMillis() - startMs
                    )
                )
                logLedger(taskType, batch, key, status, attempts, result.saved, result.skipped,
                    System.currentTimeMillis() - startMs)
                return result
            } catch (e: Exception) {
                // 第二次失败（或不可重试）都走这里：记账后原样抛出
                if (attempts > MAX_RETRY || !retryable(e)) {
                    writeQuietly(
                        StockSyncLedgerEntity(
                            batchId = batch,
                            taskType = taskType.code,
                            taskKey = key,
                            status = SyncLedgerStatus.FAILED,
                            attempts = attempts,
                            totalRows = 0,
                            savedRows = 0,
                            skippedRows = 0,
                            errorMsg = briefMessage(e),
                            startedAt = startedAt,
                            finishedAt = LocalDateTime.now(),
                            costMs = System.currentTimeMillis() - startMs
                        )
                    )
                    log.warn(
                        "{} 同步失败（已尝试 {} 次）批次={} 期号={} 原因={}",
                        taskType.label, attempts, batch, key, e.message
                    )
                    throw e
                }
                log.warn(
                    "{} 第 {} 次失败，{}ms 后重试一次 批次={} 期号={} 原因={}",
                    taskType.label, attempts, RETRY_DELAY_MS, batch, key, e.message
                )
                sleepQuietly(RETRY_DELAY_MS)
            }
        }
    }

    /** 生成批次 id，形如 `INDICATOR-20261209-171230-A3F9`，可读且能一眼看出是哪类任务哪一轮 */
    fun newBatchId(taskType: SyncLedgerTaskType): String {
        val time = LocalDateTime.now().format(BATCH_TIME)
        val suffix = String.format("%04X", ThreadLocalRandom.current().nextInt(0x10000))
        return "${taskType.code}-$time-$suffix"
    }

    /** 按批次查全部记录 */
    fun listByBatch(batchId: String): List<StockSyncLedgerEntity> = mapper.selectByBatch(batchId)

    /**
     * 查最近记录。
     *
     * @param taskType 任务类型 code，null/空 不过滤
     * @param status   状态，null/空 不过滤
     * @param limit    条数上限，收敛到 1~500（防止一次拉全表把内存打满）
     */
    fun listRecent(taskType: String?, status: String?, limit: Int?): List<StockSyncLedgerEntity> =
        mapper.selectRecent(
            taskType = taskType?.takeIf { it.isNotBlank() }?.uppercase(),
            status = status?.takeIf { it.isNotBlank() }?.uppercase(),
            limit = (limit ?: DEFAULT_LIMIT).coerceIn(1, MAX_LIMIT)
        )

    /**
     * 可重试判定：只重试上游「网络/HTTP 层」失败。
     *
     * 400（入参错）、409（并发冲突）、503（本地库不可用）都不重试 ——
     * 前两个重试一万次也是同样结果，第三个重试只会拖长故障时间。
     */
    private fun retryable(e: Exception): Boolean {
        val biz = e as? BizException ?: return false
        return biz.code == ErrorCode.UPSTREAM_ERROR.code && biz.cause != null
    }

    /**
     * 写账本，失败只记日志。
     *
     * 用独立 try 而非包进主流程事务（主流程本来也没有事务），
     * 这样账本写失败不会让已经落库的数据被回滚，也不会改变对调用方的返回。
     */
    private fun writeQuietly(entity: StockSyncLedgerEntity) {
        runCatching { mapper.upsert(entity) }
            .onFailure {
                log.error(
                    "写同步账本失败（不影响同步结果）任务={} 批次={} 期号={} 状态={}",
                    entity.taskType, entity.batchId, entity.taskKey, entity.status, it
                )
            }
    }

    private fun logLedger(
        taskType: SyncLedgerTaskType,
        batchId: String,
        taskKey: String,
        status: String,
        attempts: Int,
        saved: Int,
        skipped: Int,
        costMs: Long
    ) {
        // 失败/空数据用 WARN，成功用 INFO：日志级别本身就该能当过滤条件用
        if (status == SyncLedgerStatus.SUCCESS) {
            log.info(
                "同步账本 任务={} 批次={} 期号={} 结果={} 尝试={} 入库={} 跳过={} 耗时={}ms",
                taskType.label, batchId, taskKey, status, attempts, saved, skipped, costMs
            )
        } else {
            log.warn(
                "同步账本 任务={} 批次={} 期号={} 结果={} 尝试={} 入库={} 跳过={} 耗时={}ms",
                taskType.label, batchId, taskKey, status, attempts, saved, skipped, costMs
            )
        }
    }

    /** 期号归一：空白段丢掉、拼接、超长截断；全空用 "ALL" 占位（唯一键不接受 NULL） */
    private fun normalizeKey(taskKey: String?): String {
        val key = taskKey?.trim().orEmpty().ifEmpty { "ALL" }
        return if (key.length <= MAX_KEY_LENGTH) key else key.take(MAX_KEY_LENGTH)
    }

    /** 异常 → 一句能直接落库的原因，堆栈留在日志里 */
    private fun briefMessage(e: Exception): String {
        val message = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
        return if (message.length <= MAX_ERROR_LENGTH) message else message.take(MAX_ERROR_LENGTH) + "…"
    }

    /** 重试等待；被中断则恢复标记并直接返回（让上层按原有中断语义处理） */
    private fun sleepQuietly(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    companion object {
        /**
         * 期号拼接工具：把入参里非空的部分按 `|` 拼起来。
         *
         * 例：每日指标的 (tsCode, tradeDate, startDate, endDate) → `600519.SH|20261201|20261208`
         * 为什么不各自拼：四个 service 各写一遍一定会出现分隔符不一致（有人用 `_` 有人用 `-`），
         * 到时候按期号查库就得试好几种写法。
         */
        fun keyOf(vararg parts: String?): String =
            parts.mapNotNull { it?.trim() }.filter { it.isNotEmpty() }
                .joinToString("|")
                .ifEmpty { "ALL" }

        /** 重试次数上限：1 表示「失败后再试一次」，共 2 次请求 */
        private const val MAX_RETRY = 1

        /**
         * 重试等待 2 秒。
         *
         * 不给更长：能靠等待救回来的只有「瞬时连接失败」，2 秒足够；
         * 限流场景本来就不重试（见 retryable），所以不需要分钟级退避。
         * 也不给更短：Python 侧刚崩时立刻重连，大概率还是失败。
         */
        private const val RETRY_DELAY_MS = 2_000L

        private val BATCH_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

        private const val DEFAULT_LIMIT = 50
        private const val MAX_LIMIT = 500
        private const val MAX_KEY_LENGTH = 64
        private const val MAX_ERROR_LENGTH = 500
    }
}
