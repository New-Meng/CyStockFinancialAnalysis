package com.example.StocktKtService.mybatis.mapper.reptilecallv2.task

import com.example.StocktKtService.mybatis.entity.reptilecallv2.task.SyncTaskEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param
import java.time.LocalDateTime

/**
 * sync_task_v2 表的 Mapper。
 *
 * 注意：项目没开 map-underscore-to-camel-case，所有查询列都必须靠 XML 的 resultMap 显式映射。
 * SQL 位于 resources/mappers/reptilecallv2/task/SyncTaskMapper.xml。
 */
@Mapper
interface SyncTaskMapper {

    /** 插入任务主行；useGeneratedKeys 把自增 id 回填到 entity.id */
    fun insert(entity: SyncTaskEntity): Int

    fun selectById(id: Long): SyncTaskEntity?

    fun selectByTaskNo(taskNo: String): SyncTaskEntity?

    /** 删除任务主行（调用方在同一事务内先删明细；水位表与业务数据表不动） */
    fun deleteById(@Param("id") id: Long): Int

    /** 按状态查（用于启动前检查是否有上次进程中断遗留的 RUNNING 任务） */
    fun selectByStatus(status: String): List<SyncTaskEntity>

    /**
     * 任务分页列表（按 id 倒序）；status / taskType 为空表示不过滤。
     * createTimeFrom / createTimeTo 按任务创建时间过滤：前者闭区间 >=，后者右开区间 <（调用方把日期换算好）。
     */
    fun selectRecent(
        @Param("status") status: String?,
        @Param("taskType") taskType: String?,
        @Param("createTimeFrom") createTimeFrom: LocalDateTime?,
        @Param("createTimeTo") createTimeTo: LocalDateTime?,
        @Param("offset") offset: Int,
        @Param("limit") limit: Int
    ): List<SyncTaskEntity>

    /** 任务分页列表的总数（过滤条件与 [selectRecent] 完全一致） */
    fun countRecent(
        @Param("status") status: String?,
        @Param("taskType") taskType: String?,
        @Param("createTimeFrom") createTimeFrom: LocalDateTime?,
        @Param("createTimeTo") createTimeTo: LocalDateTime?
    ): Long

    /**
     * 领取任务开始执行：置 RUNNING、写本次开始时间、attempt_count+1、清上一次的结束时间与错误。
     * 只允许从 PENDING / PAUSED / 遗留的 RUNNING 领取，返回 0 表示状态已被别人改掉。
     */
    fun markRunning(@Param("id") id: Long, @Param("startedAt") startedAt: LocalDateTime): Int

    /**
     * 写任务状态与收尾信息（终态、暂停、或启动失败回退）。
     * 不碰计数列——计数由 [recomputeCounters] 从明细表重算，避免两处数字对不上。
     */
    fun markFinished(
        @Param("id") id: Long,
        @Param("status") status: String,
        @Param("finishedAt") finishedAt: LocalDateTime?,
        @Param("errorMsg") errorMsg: String?
    ): Int

    /**
     * retry 就地重跑：把已结束且有失败明细的任务（PARTIAL_SUCCESS / FAILED）打回 PENDING，
     * 清掉上次的结束时间与错误（计数由 [recomputeCounters] 重算），由调用方再 start。
     * 返回 0 表示状态已被别人改掉。
     */
    fun resetToPending(@Param("id") id: Long): Int

    /**
     * 明细跑完一条后累加任务进度，让 status 接口在长任务执行中也能看到实时计数。
     * 收尾时会用 [recomputeCounters] 以明细表为准重算一遍，防止中断/重复累加造成偏差。
     */
    fun addProgress(
        @Param("id") id: Long,
        @Param("successDelta") successDelta: Int,
        @Param("emptyDelta") emptyDelta: Int,
        @Param("failedDelta") failedDelta: Int,
        @Param("totalRowsDelta") totalRowsDelta: Long,
        @Param("savedRowsDelta") savedRowsDelta: Long,
        @Param("skippedRowsDelta") skippedRowsDelta: Long
    ): Int

    /** 从明细表重算任务的全部计数（任务收尾/暂停时调用，权威值） */
    fun recomputeCounters(@Param("id") id: Long): Int
}
