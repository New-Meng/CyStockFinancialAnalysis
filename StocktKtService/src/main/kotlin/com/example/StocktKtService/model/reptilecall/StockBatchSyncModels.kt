package com.example.StocktKtService.model.reptilecall

import io.swagger.v3.oas.annotations.media.Schema

/**
 * 批量同步（跑批）的生命周期状态。
 *
 * 只有三个状态，刻意不做 PAUSED：本轮的起点持久化在 stock_sync_batch_cursor 里，
 * 「暂停后再点 start」和「进程重启后再点 start」走的是同一条续跑路径
 * （沿用旧的 round_started_at，已成功的股票被水位线自动排除），
 * 所以多一个 PAUSED 状态除了让前端多写一个分支之外没有意义。
 */
@Schema(description = "批量同步状态")
enum class BatchState {
    /** 空闲：没有批次在执行 */
    @Schema(description = "空闲")
    IDLE,

    /** 执行中：正在按间隔逐只同步 */
    @Schema(description = "执行中")
    RUNNING,

    /** 正在收尾：已收到暂停请求，等当前这只跑完就停 */
    @Schema(description = "正在收尾（已受理暂停）")
    STOPPING
}

/**
 * 本轮退出的原因。
 *
 * 三态：正常跑完 / 主动停止 / 异常终止。
 * 不设「预算耗尽」——工作量不再由时间或条数上限控制，跑到候选集为空就是 FINISHED。
 */
@Schema(description = "批量同步退出原因")
enum class BatchStopReason {
    /** 两个阶段的候选集都跑完 */
    @Schema(description = "候选列表已全部处理完")
    FINISHED,

    /** 收到暂停请求 */
    @Schema(description = "收到暂停请求，主动停止")
    STOPPED,

    /** 循环本身抛异常（取数失败、账本表缺失等） */
    @Schema(description = "执行异常终止")
    FAILED
}

/**
 * 单个阶段的结果统计。
 *
 * 拆成两个阶段是因为它们的语义不同：第一阶段是「全量」，第二阶段是「补失败」。
 * 混成一个计数器，就说不清「跑完 5000 只里失败 40 只，重试后还剩几只」。
 */
@Schema(description = "批量同步单个阶段的结果")
data class StockPhaseSummary(
    @get:Schema(description = "阶段编号：1=全量，2=失败重试", example = "1")
    val phase: Int,

    @get:Schema(description = "本阶段候选数量", example = "5659")
    val planned: Int,

    @get:Schema(description = "本阶段已处理数量（含成功、失败、跳过）", example = "5659")
    val done: Int,

    @get:Schema(description = "全部块都成功的数量", example = "5600")
    val ok: Int,

    @get:Schema(description = "有块失败的数量", example = "52")
    val fail: Int,

    @get:Schema(description = "跳过的数量：该股票正被另一个请求同步（409 冲突），不计入失败", example = "7")
    val skipped: Int,

    @get:Schema(description = "本阶段耗时（毫秒）", example = "17100000")
    val elapsedMs: Long
)

/**
 * 批量同步的实时快照（start / pause / status 三个接口的统一响应体）。
 *
 * 三条轮询路径都返回同一个结构，调用方只需要一套解析逻辑：
 * 启动后拿到 RUNNING（phase=1），第二阶段拿到 RUNNING（phase=2），
 * 暂停时拿到 STOPPING，跑完拿到 IDLE + lastSummary。
 *
 * 计数类字段（plannedCount/done/ok/fail/skipped）**只反映当前阶段**：
 * 进第二阶段时会被清零重计。要看完整结果请用 lastSummary（含两个阶段）。
 */
@Schema(description = "批量同步状态快照")
data class StockBatchRunSnapshot(
    @get:Schema(description = "当前状态：IDLE / RUNNING / STOPPING", example = "RUNNING")
    val state: String,

    @get:Schema(description = "当前阶段：1=全量，2=失败重试；空闲时为 0", example = "1")
    val phase: Int = 0,

    @get:Schema(
        description = "本次启动时间；空闲时为 null（本轮已结束，时间看 lastSummary）",
        example = "2026-12-07 15:40:00"
    )
    val startedAt: String? = null,

    @get:Schema(
        description = "本轮真正的起点。新开一轮时等于 startedAt；续跑时早于 startedAt（是上次开始时的那一刻）",
        example = "2026-12-07 01:30:00"
    )
    val roundStartedAt: String? = null,

    @get:Schema(
        description = "本次启动是否为续跑：true 表示接着上一轮没跑完的继续，" +
            "false 表示这是一个全新的轮次（或用了 restart 强制重置）"
    )
    val resumed: Boolean = false,

    @get:Schema(description = "本次使用的基础间隔（秒）；实际间隔 = 本值 + 随机 2~5 秒", example = "3")
    val intervalSeconds: Int = 0,

    @get:Schema(description = "当前阶段的候选数量", example = "5659")
    val plannedCount: Int = 0,

    @get:Schema(description = "当前阶段已处理数量（含成功、失败、跳过）", example = "317")
    val done: Int = 0,

    @get:Schema(description = "当前阶段成功数量（全部块都成功才算）", example = "310")
    val ok: Int = 0,

    @get:Schema(description = "当前阶段失败数量", example = "7")
    val fail: Int = 0,

    @get:Schema(description = "当前阶段跳过数量：该股票正被另一个请求同步（409 冲突），不计入失败", example = "1")
    val skipped: Int = 0,

    @get:Schema(
        description = "正在处理的股票代码；空闲时为 null。暂停后它会一直显示到这只跑完",
        example = "600519"
    )
    val currentCode: String? = null,

    @get:Schema(
        description = "本轮已耗时（毫秒），从本轮起点算起（续跑时包含之前几次启动的时间）；" +
            "空闲时恒为 0，本轮总耗时请看 lastSummary.elapsedMs",
        example = "128000"
    )
    val elapsedMs: Long = 0,

    @get:Schema(description = "是否已受理暂停请求但尚未真正停下")
    val stopPending: Boolean = false,

    @get:Schema(description = "第一阶段已完成时的结果；还没跑完第一阶段为 null")
    val phase1: StockPhaseSummary? = null,

    @get:Schema(description = "最近一次已完成的本轮汇总；从没跑过为 null")
    val lastSummary: StockBatchSummary? = null
)

/**
 * 一轮跑批的结束汇总。
 *
 * 刻意保留在内存里（不落库）：它是「可观测性」而不是「业务数据」。
 * 业务数据在 stock_sync_task 里，本轮身份在 stock_sync_batch_cursor 里，
 * 进程重启丢了它也不影响续跑（续跑只看游标和 last_success_at）。
 * 以后真需要历史批次记录，再加一张批次表，别把这张快照当账本用。
 */
@Schema(description = "批量同步结束汇总")
data class StockBatchSummary(
    @get:Schema(description = "退出的原因：FINISHED / STOPPED / FAILED")
    val stopReason: String,

    @get:Schema(description = "本次使用的基础间隔（秒）", example = "3")
    val intervalSeconds: Int,

    @get:Schema(description = "第一阶段（全量）结果")
    val phase1: StockPhaseSummary,

    @get:Schema(description = "第二阶段（失败重试）结果；第一阶段被中断则为 null")
    val phase2: StockPhaseSummary? = null,

    @get:Schema(description = "总耗时（毫秒）", example = "1500000")
    val elapsedMs: Long,

    @get:Schema(description = "开始时间", example = "2026-12-07 01:30:00")
    val startedAt: String,

    @get:Schema(description = "结束时间", example = "2026-12-07 01:55:00")
    val finishedAt: String
)
