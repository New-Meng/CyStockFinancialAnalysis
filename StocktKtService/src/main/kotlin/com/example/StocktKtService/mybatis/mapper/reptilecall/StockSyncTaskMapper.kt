package com.example.StocktKtService.mybatis.mapper.reptilecall

import com.example.StocktKtService.mybatis.entity.reptilecall.StockSyncTaskEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param
import java.time.LocalDateTime

/**
 * stock_sync_task 表的数据访问接口。
 *
 * SQL 位于 resources/mappers/reptilecall/StockSyncTaskMapper.xml。
 */
@Mapper
interface StockSyncTaskMapper {

    /**
     * 写入/覆盖一条任务状态，依赖唯一索引 uk_code_task_type。
     *
     * 分三次调用构成状态流转：RUNNING → SUCCESS / FAILED。
     * 之所以不在最后统一写一次：同步接口中途被网关掐断或进程被杀时，
     * 先落 RUNNING 才能留下「结果不可信」的痕迹。
     *
     * @return 受影响行数（新增 1 / 更新 2 / 未变 0）
     */
    fun upsert(entity: StockSyncTaskEntity): Int

    /**
     * 按股票代码查全部任务状态，按任务类型固定顺序返回，用于排查「缺哪块」。
     */
    fun selectByCode(@Param("code") code: String): List<StockSyncTaskEntity>

    /**
     * 标记「该股票的数据是这一刻的」—— 只在一次全量同步全部块都成功时调用。
     *
     * 不由 upsert 顺带完成的原因：upsert 在写 RUNNING 时也要跑，
     * 若让它带 last_success_at，每次开始同步都会把上次的成功时间清空，
     * 这只股票就会被误判成「从没跑过」，永远排在轮转队首。
     *
     * @return 更新的行数（正常情况下等于该股票的任务块数）
     */
    fun updateLastSuccessAt(
        @Param("code") code: String,
        @Param("lastSuccessAt") lastSuccessAt: LocalDateTime
    ): Int

    /**
     * 第一阶段的候选集：**本轮开始前还没成功过的全部股票**，不设条数上限——一次跑全量。
     *
     * 判据 `last_success_at IS NULL OR < since`，`since` = 本轮启动时刻。效果是：
     * - 正常启动 → 全市场都在候选里（上一次成功的时刻必然早于本轮开始），即一次全量扫描；
     * - 运行期间被别的请求同步成功的股票（last_success_at 被刷成「现在」> since）
     *   不会混进来，第二阶段/重查都安全。
     *
     * 注意这里**没有断点续跑**：进程中断后重新 start，`since` 会变成新的「现在」，
     * 已成功过的股票仍满足 `< since`，会被重新扫一遍。这是「一轮 = 把全家扫一遍」
     * 这个定义的必然结果——想要「接着上次跑」，得把 since 落库成批次表，
     * 那是另一套机制，别指望这一列。
     *
     * 两级排序键（都用不上索引，理由见 XML）：
     * 1. last_success_at（NULL 视为 1970）—— 从没成功过的排最前，数据最旧的其次；
     * 2. finished_at（NULL 视为 1970）—— 把「刚失败过的」压在「从没跑过的」之后，
     *    避免上游压根没数据的股票（退市/B 股）永远排第一、每轮白烧配额。
     *
     * @param taskType 用哪块任务的账本作为水位线代表，传 SHAREHOLDER_TOTAL 即可
     * @param since    本轮开始时间
     */
    fun selectStalestSince(
        @Param("taskType") taskType: String,
        @Param("since") since: LocalDateTime
    ): List<String>

    /**
     * 第二阶段的候选集：本轮里「没成功过」的股票，用于重试。
     *
     * 判据是 `status IN ('FAILED','RUNNING')` 且 `finished_at IS NULL 或 >= since`：
     * - FAILED：本轮跑过但失败了；
     * - RUNNING：进程在同步途中被杀，账本停在 RUNNING 且 finished_at 为 NULL
     *   （写 RUNNING 时不带 finished_at，见 upsert 注释）。这类「结果不可信」的记录
     *   必须算进重试集合，否则只查 FAILED 会把它们漏掉。
     *
     * **刻意不加 task_type 过滤**：一只股票只要有一块失败就该重跑，
     * 而失败的那块不一定是 SHAREHOLDER_TOTAL。加上 task_type 过滤会漏掉
     * 「股东户数成功、关键指标失败」这类情况。
     *
     * 不加 last_success_at 条件也能保证不重复：全部块都成功的股票，
     * 所有行都是 SUCCESS，不会被这里选中。
     *
     * @param since 本轮开始时间，用于排除往轮的历史失败
     */
    fun selectRetryCodesSince(@Param("since") since: LocalDateTime): List<String>
}
