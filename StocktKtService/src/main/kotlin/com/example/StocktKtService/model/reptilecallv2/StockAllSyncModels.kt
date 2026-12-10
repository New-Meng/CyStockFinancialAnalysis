package com.example.StocktKtService.model.reptilecallv2

import io.swagger.v3.oas.annotations.media.Schema

/**
 * 「合计同步」的进度快照：循环 `stock_code_name_v2` 全表，逐股同步若干类数据。
 *
 * 为什么单独一套结构而不是复用 [IndicatorFullSyncSnapshot]：
 * 后者的进度单位是「报告期」，一共 47 个；这里的单位是「股票 × 任务类型」，
 * 一共 5583 × 2 = 11166 个。用同一套字段名表达两种粒度，只会让 donePeriods
 * 这种名字在合计同步里变成谎言。
 *
 * **计数的三个口径必须分清**，否则「跑完了但只进了一半数据」会看不出原因：
 * - [totalStocks]/[doneStocks]：外层循环的股票只数（断点续跑时已成功的也算 done）；
 * - [totalUnits]/[doneUnits]：真正的执行单元数 = 股票数 × 任务类型数，
 *   断点续跑被跳过的单元不算 done，单独计入 [resumedUnits]；
 * - [failedUnits]/[emptyUnits]：失败与上游空数据，都按单元计（不是按股票）。
 */
@Schema(description = "v2 合计同步进度快照")
data class StockAllSyncSnapshot(
    @Schema(description = "IDLE / RUNNING / STOPPING")
    val state: String,

    @Schema(description = "批次 id：断点续跑时把它原样传回来即可接着上次跑")
    val batchId: String?,

    @Schema(description = "本次纳入的任务类型 code 列表")
    val taskTypes: List<String>,

    @Schema(description = "落库下限（报告期末 >= 此值），如 20150101")
    val startDate: String?,

    @Schema(description = "循环名单的股票总数")
    val totalStocks: Int,

    @Schema(description = "已处理的股票只数（含被断点续跑跳过的）")
    val doneStocks: Int,

    @Schema(description = "执行单元总数 = totalStocks × taskTypes.size")
    val totalUnits: Int,

    @Schema(description = "实际执行过的单元数（不含 resume 跳过的）")
    val doneUnits: Int,

    @Schema(description = "断点续跑时因账本已成功/已空而跳过的单元数")
    val resumedUnits: Int,

    @Schema(description = "失败单元数")
    val failedUnits: Int,

    @Schema(description = "上游返回空数据的单元数（不算失败）")
    val emptyUnits: Int,

    @Schema(description = "累计入库行数")
    val savedRows: Long,

    @Schema(description = "累计跳过行数（缺键 + 重复 + 早于 startDate 被过滤）")
    val skippedRows: Long,

    @Schema(description = "当前正在处理（或最后处理过）的 ts_code")
    val currentTsCode: String?,

    @Schema(description = "当前正在处理（或最后处理过）的任务类型 code")
    val currentTaskType: String?,

    @Schema(description = "耗时（毫秒）；结束时保留上一轮的最终值")
    val elapsedMs: Long,

    @Schema(description = "本轮开始/结束时间，格式 yyyy-MM-dd HH:mm:ss")
    val startedAt: String?,
    val finishedAt: String?,

    @Schema(description = "已收到停止请求，当前单元跑完就退出")
    val stopPending: Boolean,

    @Schema(description = "失败明细，最多保留最近 $MAX_FAILURES_KEPT 条（11166 个单元全失败时全量返回会撑爆响应体）")
    val failures: List<StockSyncFailure>,

    @Schema(description = "true 表示 failures 被截断了，真实失败数看 failedUnits")
    val failuresTruncated: Boolean
) {
    companion object {
        /** 失败明细保留上限：够定位问题，又不至于让响应体变成几 MB */
        const val MAX_FAILURES_KEPT = 200
    }
}

/** 一个执行单元的失败记录：哪只股票、哪类任务、为什么 */
@Schema(description = "合计同步的失败单元")
data class StockSyncFailure(
    @Schema(description = "任务类型 code，如 SHAREHOLDER_TOTAL")
    val taskType: String,

    @Schema(description = "股票代码，如 600519.SH")
    val tsCode: String,

    @Schema(description = "失败原因，截断到 200 字")
    val reason: String
)
