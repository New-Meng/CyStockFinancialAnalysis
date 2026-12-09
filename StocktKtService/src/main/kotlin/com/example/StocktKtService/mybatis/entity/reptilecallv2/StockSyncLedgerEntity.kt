package com.example.StocktKtService.mybatis.entity.reptilecallv2

import java.time.LocalDateTime

/**
 * v2 同步账本实体，对应表 stock_sync_ledger_v2。
 *
 * 一条 = 一次「可独立重试的最小同步单元」的结局：
 * 指标是「一期」，其余三个接口是「一次调用」。
 *
 * 字段与表一一对应，不做任何派生计算 —— 这张表的唯一用途是事后排查，
 * 在写入侧做聚合会让「当时到底发生了什么」变得不可还原。
 *
 * [attempts] 与 [status] 是两个独立维度，别混：
 * attempts=2 + SUCCESS 表示「第一次失败、重试救回来了」，这是好结果；
 * attempts=1 + FAILED 表示「一次就挂、连重试的机会都没有」（例如入参 400）。
 */
data class StockSyncLedgerEntity(
    /** 自增主键 */
    var id: Long? = null,

    /** 批次 id：一轮全量共享一个，单次调用自成一批 */
    var batchId: String = "",

    /** 任务类型，取 [com.example.StocktKtService.model.reptilecallv2.SyncLedgerTaskType.code] */
    var taskType: String = "",

    /** 期号/任务键，最长 64；空串表示「本次调用没有可定位的期号」 */
    var taskKey: String = "",

    /** 结果，取 [com.example.StocktKtService.model.reptilecallv2.SyncLedgerStatus] 的常量 */
    var status: String = "",

    /** 尝试次数，1 表示一次成功或一次就失败 */
    var attempts: Int = 1,

    /** 上游原始行数 */
    var totalRows: Int = 0,

    /** 入库行数 */
    var savedRows: Int = 0,

    /** 跳过行数 */
    var skippedRows: Int = 0,

    /** 失败原因，成功为 null */
    var errorMsg: String? = null,

    /** 开始时间 */
    var startedAt: LocalDateTime = LocalDateTime.now(),

    /** 结束时间 */
    var finishedAt: LocalDateTime = LocalDateTime.now(),

    /** 总耗时（含重试等待），毫秒 */
    var costMs: Long = 0
)
