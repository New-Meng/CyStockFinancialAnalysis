package com.example.StocktKtService.model.reptilecallv2

import io.swagger.v3.oas.annotations.media.Schema

/**
 * 「增量同步」的进度快照：按**公告日**从上游补最近若干天的股东户数 / 分红送股。
 *
 * 与 [StockAllSyncSnapshot] 的区别是计量单位：
 * 合计同步的单位是「股票 × 任务类型」（11166 个，1.5 小时）；
 * 增量的单位是「公告日 × 数据维度」（一天最多 3 个，通常 3~30 秒）。
 *
 * **三个计数的口径**（混起来会让「跑完了但没入库」看不出原因）：
 * - [totalUnits]：本轮要打的单元数 = 待跑天数 × 维度数；
 * - [doneUnits]：已执行完的单元数（成功 + 空数据 + 失败）；
 * - [emptyUnits]：上游返回 0 行的单元数 —— 非交易日、无公告，**不算失败**。
 */
@Schema(description = "v2 增量同步进度快照")
data class StockIncrementalSnapshot(
    @Schema(description = "IDLE / RUNNING（增量不提供停止，不会出现 STOPPING）")
    val state: String,

    @Schema(description = "批次 id，仅用于审计；增量续跑不依赖它")
    val batchId: String?,

    @Schema(description = "本次纳入的逻辑任务类型：SHAREHOLDER_TOTAL / SHARE_OUT_BONUS")
    val taskTypes: List<String>,

    @Schema(description = "账本维度数：股东户数 1 个 + 分红 2 个（公告日 / 实施公告日）")
    val dimensions: Int,

    @Schema(description = "实际回看天数（自适应结果，可能大于请求的 lookbackDays）")
    val lookbackDays: Int,

    @Schema(description = "窗口起点，格式 yyyy-MM-dd；与 windowEnd 一起表示实际补的日期范围")
    val windowStart: String?,
    val windowEnd: String?,

    @Schema(description = "待跑天数（窗口内需要（重新）扫描的天数）")
    val pendingDates: Int,

    @Schema(
        description = "超出基础窗口、因历史缺口被自动纳入的天数；0 表示只有例行的最近几天重扫，" +
            "大于 0 说明这次真的把断掉的缺口补齐了"
    )
    val extraDays: Int,

    @Schema(description = "待跑单元总数 = pendingDates × dimensions")
    val totalUnits: Int,

    @Schema(description = "已执行单元数（成功 + 空 + 失败）")
    val doneUnits: Int,

    @Schema(description = "失败单元数（重试一次后仍失败）")
    val failedUnits: Int,

    @Schema(description = "上游返回 0 行可入库的单元数（非交易日 / 无公告，不算失败）")
    val emptyUnits: Int,

    @Schema(description = "累计入库行数")
    val savedRows: Long,

    @Schema(description = "累计跳过行数（缺键 + 重复 + 下游被过滤）")
    val skippedRows: Long,

    @Schema(description = "上游返回触及单次上限（数据可能不完整）的次数")
    val truncatedHits: Int,

    @Schema(description = "当前处理到的日期 yyyy-MM-dd 与账本维度")
    val currentDate: String?,
    val currentTaskType: String?,

    @Schema(description = "耗时（毫秒）；结束后保留上一轮最终值")
    val elapsedMs: Long,

    @Schema(description = "本轮开始/结束时间，格式 yyyy-MM-dd HH:mm:ss")
    val startedAt: String?,
    val finishedAt: String?,

    @Schema(description = "失败明细，最多保留 $MAX_FAILURES_KEPT 条")
    val failures: List<StockIncrementalFailure>,

    @Schema(description = "true 表示 failures 被截断，真实失败数看 failedUnits")
    val failuresTruncated: Boolean
) {
    companion object {
        /** 失败明细保留上限；增量单元本来就少，200 条足够覆盖极端断网场景 */
        const val MAX_FAILURES_KEPT = 200
    }
}

/**
 * 增量同步的失败单元。
 *
 * 与 [StockSyncFailure] 分开而不是复用一个「tsCode 字段装日期」的结构：
 * 增量维度里没有股票概念，把日期塞进 tsCode 会让日志和接口同时说谎，
 * 排查时很容易被误导成「这只股票出问题了」。
 */
@Schema(description = "增量同步的失败单元")
data class StockIncrementalFailure(
    @Schema(description = "公告日，yyyy-MM-dd")
    val bizDate: String,

    @Schema(description = "账本维度 code，如 SHARE_OUT_BONUS_IMP")
    val taskType: String,

    @Schema(description = "失败原因，截断到 200 字")
    val reason: String
)
