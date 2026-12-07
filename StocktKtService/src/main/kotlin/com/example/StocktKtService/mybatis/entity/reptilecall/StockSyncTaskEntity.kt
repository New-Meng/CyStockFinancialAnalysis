package com.example.StocktKtService.mybatis.entity.reptilecall

import java.time.LocalDateTime

/**
 * 全量同步执行账本实体，对应表 stock_sync_task。
 *
 * 幂等键 (code, task_type)：每只股票每块任务恒定一行，重复同步只覆盖状态。
 * 这张表只回答一个问题 —— 「这只股票的这块数据，上一次跑成什么样了」，
 * 不承担调度职责（没有 next_retry_at / 租约字段）。
 *
 * attempt_count 由 SQL 侧自增（`attempt_count = attempt_count + 1`），
 * Java 侧传什么都不会生效，查询时才读出来用。
 */
data class StockSyncTaskEntity(
    var id: Long? = null,

    /** 股票代码，6 位数字 */
    var code: String = "",

    /** 任务类型，取 StockSyncTaskType.name */
    var taskType: String = "",

    /** 执行状态：RUNNING / SUCCESS / FAILED */
    var status: String = "",

    /** 本次写入条数（过滤去重后） */
    var saved: Int = 0,

    /** 因缺主键被跳过的条数 */
    var skipped: Int = 0,

    /** 分批写入的批次数 */
    var batches: Int = 0,

    /** 本次耗时（毫秒） */
    var costMs: Long = 0,

    /** 失败原因，截断 500 字；成功时为 null */
    var errorMsg: String? = null,

    /** 累计执行次数（含手动重试） */
    var attemptCount: Int = 1,

    /** 本次开始时间 */
    var startedAt: LocalDateTime? = null,

    /** 本次结束时间；RUNNING 时为空 */
    var finishedAt: LocalDateTime? = null,

    /**
     * 最近一次「三块全部成功」的时间；从没成功过为 null。
     *
     * 与 finishedAt 是两个不同的问题：finishedAt 是「最近一次执行是什么时候」（审计），
     * lastSuccessAt 是「数据是什么时候的」（新鲜度）。轮转调度按后者排序。
     *
     * 刻意不参与 upsert：写 RUNNING 时若顺手带上它，会把上次的成功时间清成 null，
     * 让这只股票被误判成「从没跑过」。它只由 updateLastSuccessAt 单独更新。
     */
    var lastSuccessAt: LocalDateTime? = null,

    /**
     * 本次写入「累计执行次数」的增量，**不是表字段**，只参与 upsert 的自增计算。
     *
     * 一次执行会 upsert 两次（RUNNING 一次、终态一次），如果无脑自增，
     * attempt_count 会变成实际次数的两倍。所以约定：写 RUNNING 时传 1，
     * 写终态时传 0（用 copy / 新建时显式置 0）。
     */
    var attemptIncrement: Int = 1
)
