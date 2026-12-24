package com.example.StocktKtService.mybatis.mapper.reptilecallv2

import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * sync_checkpoint_v2 表的 Mapper。
 *
 * 水位线只进不退：乱序完成、补历史任务、重跑旧窗口都不能把 cursor_date 拉回去。
 * 单调更新 SQL 与赋值顺序陷阱写在 XML 注释里（也是 建表sql/stock.sql 的设计说明）。
 */
@Mapper
interface SyncCheckpointMapper {

    /**
     * 推进（或刷新）一个数据域的水位线。
     *
     * - cursorDate 为空时只刷新 last_success_at，不动 cursor_date / last_task_id；
     * - 只有 cursorDate >= 当前 cursor_date 时才更新 last_task_id；
     * - cursor_date 单调不减（SQL 里用 CASE 比较，注意 last_task_id 必须写在 cursor_date 前面）。
     */
    fun upsert(
        @Param("dataType") dataType: String,
        @Param("scopeKey") scopeKey: String,
        @Param("cursorName") cursorName: String,
        @Param("cursorDate") cursorDate: LocalDate?,
        @Param("lastSuccessAt") lastSuccessAt: LocalDateTime,
        @Param("lastTaskId") lastTaskId: Long
    ): Int
}
