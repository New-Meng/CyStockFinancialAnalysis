package com.example.StocktKtService.mybatis.entity.reptilecallv2.task

import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 同步任务主表实体，对应 sync_task_v2（建表见 建表sql/stock.sql）。
 *
 * 字段全用 var + 默认值：Kotlin 全默认值的 data class 会生成无参构造，MyBatis 才能反射建实例。
 * 枚举/状态列在实体里保持 String：库里的值就是接口/日志里看到的字符串，不在实体层做转换，
 * 历史数据出现新状态时也不会因为 valueOf 直接炸。
 */
data class SyncTaskEntity(
    /** 自增主键 */
    var id: Long? = null,

    /** 业务任务号（对外唯一凭据，重跑/查询都按它） */
    var taskNo: String = "",

    /** 任务名称（展示/检索用，不参与幂等） */
    var taskName: String = "",

    /** 数据域：STOCK_BASIC / PRICE_DAILY / FINANCIAL_INDICATOR / SHAREHOLDER_TOTAL / SHARE_OUT_BONUS */
    var taskType: String = "",

    /** 同步模式：FULL / INCREMENTAL / RANGE */
    var syncMode: String = "FULL",

    /** 任务状态：PENDING / RUNNING / PAUSED / SUCCESS / PARTIAL_SUCCESS / FAILED / CANCELED */
    var status: String = "PENDING",

    /** 幂等键（可空）：手工任务恒为 null，当前版本不写 */
    var idempotencyKey: String? = null,

    /** 任务入参快照 JSON 文本 */
    var paramsJson: String? = null,

    /** 业务数据窗口起 */
    var dataStartDate: LocalDate? = null,

    /** 业务数据窗口止（成功且 advanceCheckpoint=1 时作为水位目标） */
    var dataEndDate: LocalDate? = null,

    /** 成功后是否推进水位线（0/1） */
    var advanceCheckpoint: Int = 1,

    /** 重跑来源任务 id；普通任务为 null */
    var retryOfTaskId: Long? = null,

    /** 明细总数 */
    var detailCount: Int = 0,

    /** 成功明细数 */
    var successCount: Int = 0,

    /** 空结果明细数 */
    var emptyCount: Int = 0,

    /** 失败明细数 */
    var failedCount: Int = 0,

    /** 上游返回行数合计 */
    var totalRows: Long = 0,

    /** 可入库行数合计 */
    var savedRows: Long = 0,

    /** 过滤/去重跳过行数合计 */
    var skippedRows: Long = 0,

    /** 被领取执行次数 */
    var attemptCount: Int = 0,

    /** 任务级错误 / 汇总提示 */
    var errorMsg: String? = null,

    /** 最近一次开始执行时间 */
    var startedAt: LocalDateTime? = null,

    /** 最近一次结束时间（PAUSED 时为空） */
    var finishedAt: LocalDateTime? = null,

    /** 创建时间 */
    var createdAt: LocalDateTime? = null,

    /** 更新时间 */
    var updatedAt: LocalDateTime? = null
)
