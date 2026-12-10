package com.example.StocktKtService.mybatis.mapper.reptilecallv2

import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockSyncLedgerEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param

/**
 * stock_sync_ledger_v2 表的数据访问接口。
 *
 * 只有「写一条」和「按几个维度读」两类操作，没有任何更新/删除的公开方法：
 * 账本是执行流水，历史一旦写下就不该被业务代码改写（重跑会插入新 batch_id 的新记录）。
 *
 * 唯一允许改写的场景是同一 (batch_id, task_type, task_key) 的重试覆盖 ——
 * 由 [upsert] 的唯一键冲突处理，而不是另开一个 update 方法，避免调用方误用它改历史。
 */
@Mapper
interface StockSyncLedgerMapper {

    /**
     * 写入或覆盖一条账本记录，依赖唯一索引 uk_batch_task_key。
     *
     * 冲突时覆盖 status / attempts / 行数 / 错误 / 时间，**不动 created_at** ——
     * created_at 记的是「这条记录第一次被写下的时刻」，重试覆盖不该改写它，
     * 否则「第一次尝试是几点」这个排查线索就丢了。
     *
     * @return 受影响行数（新增 1 / 覆盖 2 / 值未变 0），调用方不需要关心
     */
    fun upsert(entity: StockSyncLedgerEntity): Int

    /** 某一批的全部记录，按 id 升序（写入顺序 = 处理顺序） */
    fun selectByBatch(@Param("batchId") batchId: String): List<StockSyncLedgerEntity>

    /**
     * 最近若干条，可按任务类型与状态过滤。
     *
     * 两个参数都可为 null：只传 taskType 是「这类任务最近怎么样」，
     * 只传 status 是「所有任务最近的失败」，都不传是「最近发生了什么」。
     *
     * @param taskType 任务类型 code，null 表示不过滤
     * @param status   状态，null 表示不过滤
     * @param limit    条数上限，调用方负责收敛到合理范围
     */
    fun selectRecent(
        @Param("taskType") taskType: String?,
        @Param("status") status: String?,
        @Param("limit") limit: Int
    ): List<StockSyncLedgerEntity>

    /** 某一批里指定状态的记录 —— 「上一轮哪些期失败了」就靠它 */
    fun selectByBatchAndStatus(
        @Param("batchId") batchId: String,
        @Param("status") status: String
    ): List<StockSyncLedgerEntity>

    /**
     * 按「任务类型 + 期号范围」查记录，增量同步据此判断「哪些天已经扫过」。
     *
     * 跨批次查询（**不看 batch_id**）：数据有没有入库与哪一轮跑无关，
     * 昨天 A 批跑成功的天，今天 B 批不该再打一次上游。
     *
     * @param taskTypes 类型集合，如 [SHAREHOLDER_TOTAL_ANN, SHARE_OUT_BONUS_ANN, SHARE_OUT_BONUS_IMP]
     * @param fromKey   期号下界（含），yyyyMMdd 格式；定长字符串的字典序即时间序
     * @param toKey     期号上界（含）
     * @param statuses  只取这些状态，通常是 SUCCESS + EMPTY（空数据也算扫过）
     */
    fun selectByTypesAndKeyRange(
        @Param("taskTypes") taskTypes: List<String>,
        @Param("fromKey") fromKey: String,
        @Param("toKey") toKey: String,
        @Param("statuses") statuses: List<String>
    ): List<StockSyncLedgerEntity>
}
