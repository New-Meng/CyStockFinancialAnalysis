package com.example.StocktKtService.mybatis.entity.reptilecallv2.task

import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 同步任务明细实体，对应 sync_task_detail_v2。
 *
 * 一行 = 一次上游调用的最小可重试单元（一只股票 / 一个报告期 / 一个交易日 / 整表快照）。
 * 唯一键 (task_id, biz_key) 保证同一任务同一单元只有一行。
 */
data class SyncTaskDetailEntity(
    /** 自增主键 */
    var id: Long? = null,

    /** 所属任务 id */
    var taskId: Long = 0,

    /** 任务内业务键（幂等键），如 TS:600519.SH / PERIOD:20250930 / DATE:20261224 / ALL */
    var bizKey: String = "",

    /** 股票维度 TS 代码；按日期/期次展开的明细为 null */
    var tsCode: String? = null,

    /** 业务日期（公告日/报告期末/交易日）；按股票全历史/整表快照为 null */
    var bizDate: LocalDate? = null,

    /** 本次上游调用的入参快照 JSON 文本 */
    var paramsJson: String? = null,

    /** PENDING / RUNNING / SUCCESS / EMPTY / FAILED */
    var status: String = "PENDING",

    /** 上游返回行数 */
    var totalRows: Int = 0,

    /** 可入库/已入库行数 */
    var savedRows: Int = 0,

    /** 过滤/去重跳过行数 */
    var skippedRows: Int = 0,

    /** 最近一次耗时（毫秒） */
    var costMs: Long = 0,

    /** 累计执行次数 */
    var attemptCount: Int = 0,

    /** 最近一次失败原因 */
    var errorMsg: String? = null,

    /** 最近一次开始执行时间 */
    var startedAt: LocalDateTime? = null,

    /** 最近一次结束时间 */
    var finishedAt: LocalDateTime? = null,

    /** 创建时间 */
    var createdAt: LocalDateTime? = null,

    /** 更新时间 */
    var updatedAt: LocalDateTime? = null
)
