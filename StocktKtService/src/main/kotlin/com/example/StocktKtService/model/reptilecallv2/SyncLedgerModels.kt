package com.example.StocktKtService.model.reptilecallv2

import io.swagger.v3.oas.annotations.media.Schema

/**
 * v2 同步任务类型 —— 账本表 `task_type` 列的取值来源。
 *
 * **新增一个同步任务只需在这里加一个枚举项**，不用改 DDL、不用改 mapper、不用改账本服务：
 * [com.example.StocktKtService.service.reptilecallv2.SyncLedgerService.record] 只认这个枚举。
 *
 * 为什么用枚举而不是散落的字符串常量：
 * - 编译期就能挡住拼错（"INDICATER" 这种错在库里查不出来，只会表现为「查不到这一类任务」）；
 * - [code] 是落库值，[label] 是日志/接口里的中文名，两者分开，改中文名不影响已有数据。
 *
 * 落库用 [code] 而不是 `name`：`name` 跟 Kotlin 属性名绑死，枚举重命名就会把历史数据
 * 变成孤儿（旧值 `INDICATOR` 查不到新枚举 `INDICATORS`）；[code] 是显式声明，改名前先改值。
 */
@Schema(description = "v2 同步任务类型")
enum class SyncLedgerTaskType(
    /** 落库值，数据库里存这个 */
    val code: String,

    /** 中文名，只用于日志与接口展示 */
    val label: String
) {
    INDICATOR("INDICATOR", "关键指标"),
    SHAREHOLDER_TOTAL("SHAREHOLDER_TOTAL", "股东户数"),
    SHARE_OUT_BONUS("SHARE_OUT_BONUS", "分红送股"),
    PRICE_DAILY("PRICE_DAILY", "日线行情")
}

/**
 * 账本 `status` 列的取值。
 *
 * 三态而不是「成功/失败」两态：**上游返回 0 行不是失败**。
 * 非交易日拉日线、尚未披露的报告期、早期年份没有「预披露」进度，都会稳定返回空，
 * 把它们记成 FAILED 会让「失败数」失去意义 —— 每次跑历史都会有一堆假失败。
 */
object SyncLedgerStatus {
    /** 有数据入库（saved > 0） */
    const val SUCCESS = "SUCCESS"

    /** 上游正常返回但 0 行可入库（不算失败） */
    const val EMPTY = "EMPTY"

    /** 最终失败：重试也救不回来，error_msg 有原因 */
    const val FAILED = "FAILED"
}
