package com.example.StocktKtService.mybatis.mapper.reptilecallv2.task

import com.example.StocktKtService.mybatis.entity.reptilecallv2.task.SyncTaskDetailEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param
import java.time.LocalDateTime

/**
 * sync_task_detail_v2 表的 Mapper。
 *
 * 一次上游调用 = 一行明细，是执行与重跑的最小单元。
 * SQL 位于 resources/mappers/reptilecallv2/task/SyncTaskDetailMapper.xml。
 */
@Mapper
interface SyncTaskDetailMapper {

    /** 批量插入明细（任务创建/重跑时按 500 条一批调用） */
    fun insertBatch(@Param("list") list: List<SyncTaskDetailEntity>): Int

    /** 按状态取某任务的全部明细（按 id 升序）；执行器取 PENDING，启动恢复/重跑检查取 FAILED、RUNNING */
    fun selectByTaskIdAndStatus(
        @Param("taskId") taskId: Long,
        @Param("status") status: String
    ): List<SyncTaskDetailEntity>

    /** 失败明细分页查询（失败排查接口） */
    fun selectFailedPage(
        @Param("taskId") taskId: Long,
        @Param("offset") offset: Int,
        @Param("limit") limit: Int
    ): List<SyncTaskDetailEntity>

    /** 失败明细总数 */
    fun countFailedByTaskId(@Param("taskId") taskId: Long): Long

    /** 按状态统计明细数（启动前检查是否有待执行明细） */
    fun countByTaskIdAndStatus(
        @Param("taskId") taskId: Long,
        @Param("status") status: String
    ): Int

    /** 删除某任务的全部明细（删除任务时在同一事务内调用） */
    fun deleteByTaskId(@Param("taskId") taskId: Long): Int

    /**
     * 把停在 RUNNING 的明细重置回 PENDING。
     *
     * 用途：进程被杀 / 重启后，上次执行到一半的那条明细停在 RUNNING；
     * 再次 start 时先重置，才能被重新领取（attempt_count 保留，便于看出重试过几次）。
     */
    fun resetRunningToPending(@Param("taskId") taskId: Long): Int

    /**
     * 把 FAILED 的明细重置回 PENDING（retry 原任务就地重跑）。
     *
     * 只重置失败的那几条，SUCCESS / EMPTY 保持不动；attempt_count 保留（累计重试次数），
     * 本次统计列与错误信息清空，等下一次执行重写。
     */
    fun resetFailedToPending(@Param("taskId") taskId: Long): Int

    /** 领取一条明细：仅当仍是 PENDING 时置 RUNNING 并 attempt_count+1，返回 0 表示已被领取/状态不符 */
    fun claimDetail(@Param("id") id: Long, @Param("startedAt") startedAt: LocalDateTime): Int

    /** 写明细终态（SUCCESS / EMPTY / FAILED）及本次统计 */
    fun finishDetail(
        @Param("id") id: Long,
        @Param("status") status: String,
        @Param("totalRows") totalRows: Int,
        @Param("savedRows") savedRows: Int,
        @Param("skippedRows") skippedRows: Int,
        @Param("costMs") costMs: Long,
        @Param("errorMsg") errorMsg: String?,
        @Param("finishedAt") finishedAt: LocalDateTime
    ): Int
}
