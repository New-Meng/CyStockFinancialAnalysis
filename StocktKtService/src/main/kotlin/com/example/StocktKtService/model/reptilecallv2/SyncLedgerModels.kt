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

    /*
     * 单股维度的关键指标，task_key 是 tsCode（可带期号，形如 `600519.SH|20260930`）。
     *
     * 为什么不并进 INDICATOR：INDICATOR 的 task_key 是**期号**，一期一行代表「全市场这一期」；
     * 单股的 task_key 是**股票代码**，两者语义完全不同。混在一个 task_type 里，
     * 「这一期全市场跑过没有」会变成一次带 NOT LIKE 的模糊判断，
     * 而水位计算恰恰依赖这个判断准确 —— 分开之后查水位就是纯粹的等值区间查询。
     */
    INDICATOR_STOCK("INDICATOR_STOCK", "关键指标(单股)"),

    SHAREHOLDER_TOTAL("SHAREHOLDER_TOTAL", "股东户数"),
    SHARE_OUT_BONUS("SHARE_OUT_BONUS", "分红送股"),
    /** 枚举值 PRICE_DAILY 保留不改：库里已有历史账本用它做键，只更新了对外的中文名 */
    PRICE_DAILY("PRICE_DAILY", "每日指标"),

    /*
     * 下面三个是**增量同步**专用的账本维度：
     * 同样写 stock_sync_ledger_v2，但 task_key 是「一天」（yyyyMMdd）而不是股票/期号。
     *
     * 为什么不复用上面三个：增量的水位判定靠「这一天扫过没有」，
     * 而 SHAREHOLDER_TOTAL 的 task_key 是 tsCode 拼出来的键，两者语义不同，
     * 混在一起会让「查某维度已扫到哪天」变成一次模糊匹配。
     * 分成独立维度后，查水位就是一趟 `task_type IN (...) AND task_key BETWEEN ...`。
     *
     * 分红为什么拆成两个维度：预案公告日（ann_date）和实施公告日（imp_ann_date）是两条独立的抓取通道。
     * 预案那行的 ann_date 永远停在预案日，后续推进到「实施」只改 imp_ann_date，
     * 只扫 ann_date 会永久漏掉所有实施数据 —— 所以两个维度必须各自记水位。
     */
    SHAREHOLDER_TOTAL_ANN("SHAREHOLDER_TOTAL_ANN", "股东户数(按公告日)"),
    SHARE_OUT_BONUS_ANN("SHARE_OUT_BONUS_ANN", "分红送股(公告日)"),
    SHARE_OUT_BONUS_IMP("SHARE_OUT_BONUS_IMP", "分红送股(实施公告日)")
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
