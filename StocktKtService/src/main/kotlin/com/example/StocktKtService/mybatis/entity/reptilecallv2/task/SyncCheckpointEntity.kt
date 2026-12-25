package com.example.StocktKtService.mybatis.entity.reptilecallv2.task

import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 同步检查点实体，对应 sync_checkpoint_v2（建表见 建表sql/stock.sql）。
 *
 * 每个数据域一条（uk(data_type, scope_key)），全局水位 scope_key 固定 ALL。
 * 字段全用 var + 默认值，MyBatis 才能反射建实例。
 */
data class SyncCheckpointEntity(
    /** 自增主键 */
    var id: Long? = null,

    /** 数据域，与 sync_task_v2.task_type 同值 */
    var dataType: String = "",

    /** 范围键：全局水位固定 ALL */
    var scopeKey: String = "ALL",

    /** 水位线语义：TRADE_DATE 交易日 / END_DATE 报告期末 / SNAPSHOT 快照基准日 */
    var cursorName: String = "",

    /** 已成功覆盖到的业务日期（含当天）；null = 从未成功（无基线） */
    var cursorDate: LocalDate? = null,

    /** 最近一次成功同步完成时间 */
    var lastSuccessAt: LocalDateTime? = null,

    /** 最近一次把水位推到当前 cursor_date 的任务 id */
    var lastTaskId: Long? = null,

    var createdAt: LocalDateTime? = null,

    var updatedAt: LocalDateTime? = null
)
