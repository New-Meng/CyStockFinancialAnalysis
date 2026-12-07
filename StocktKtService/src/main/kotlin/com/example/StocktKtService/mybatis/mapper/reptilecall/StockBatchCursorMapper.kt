package com.example.StocktKtService.mybatis.mapper.reptilecall

import com.example.StocktKtService.mybatis.entity.reptilecall.StockBatchCursorEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param
import java.time.LocalDateTime

/**
 * stock_sync_batch_cursor（单行游标表）的数据访问接口。
 *
 * SQL 位于 resources/mappers/reptilecall/StockBatchCursorMapper.xml。
 *
 * 这张表只有两种状态：有行（本轮未完成）／无行（没有进行中的轮次）。
 * 因此这里的写操作只有三种：开启/重置一轮、累加续跑次数、推进位置，外加跑完时的删除。
 */
@Mapper
interface StockBatchCursorMapper {

    /**
     * 读游标。返回 null 表示「没有未完成的本轮」，下一次 start 应该新开一轮。
     */
    fun selectCursor(): StockBatchCursorEntity?

    /**
     * 开启新一轮（或强制重置）：把 round_started_at 刷成本次时间，阶段/位置/计数全部归零。
     *
     * 用 INSERT ... ON DUPLICATE KEY UPDATE 而不是「先删再插」：
     * 单条语句原子完成，不会出现「删掉了但插入失败」导致游标丢失的中间态。
     */
    fun resetCursor(@Param("roundStartedAt") roundStartedAt: LocalDateTime): Int

    /**
     * 续跑计数 +1。只做这一件事，不碰 round_started_at——那一列必须保持原值，
     * 否则「接着上次跑」的语义就没了。
     *
     * @return 受影响行数；0 表示游标已不存在（被并发清掉了），调用方应退化成新开一轮
     */
    fun bumpResumed(): Int

    /**
     * 推进位置。handled_count 在 SQL 侧自增，Java 侧不维护这个计数。
     *
     * @return 受影响行数；0 表示游标已不存在
     */
    fun updateProgress(@Param("phase") phase: Int, @Param("lastCode") lastCode: String): Int

    /**
     * 删除游标 = 本轮结束。下次 start 就是全新一轮、从全家第一只开始。
     */
    fun deleteCursor(): Int
}
