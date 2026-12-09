package com.example.StocktKtService.service.reptilecallv2

import com.example.StocktKtService.client.reptilecallv2.AkshareClient
import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockCodeNameEntity
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockCodeNameMapper
import org.springframework.stereotype.Service
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 股票基础信息 v2 的同步：拉 tushare 口径名单 → 原封不动写入 stock_code_name_v2。
 *
 * 与 v1 的 ReptileCallService.syncStockList 并存，互不影响（两张表、两个接口、两套字段）。
 * 刻意不合并成一个 service：v1 有「type 转大写、bourse 转小写、按 code 去重」那一整套整形口径，
 * v2 的约定恰好相反——接口给什么就存什么。把两种相反的语义塞进一个类，
 * 以后改 v1 的整形规则很容易顺手把 v2 也改了。
 *
 * 「原封不动」的唯一例外是两件事，都属于「不入库就没法落数据」的必要保护，不是整形：
 * 1. ts_code 为空的记录跳过：它是唯一键且 NOT NULL，空值无法入库；
 * 2. symbol / name 为空的记录跳过：两列在表上是 NOT NULL，缺了会让整批 INSERT 失败
 *    （一条脏数据毁掉 500 条，比跳过它代价大得多）。
 * 被跳过的条数计入 SyncResult.skipped，不会静默吞掉。
 *
 * 不加 @Transactional：方法体里有读超时 20s 的 HTTP 调用，包事务等于占住一个 Hikari 连接
 * 最长 20 秒（池子只有 10 个）。每批 upsert 是单条 multi-values INSERT，本身原子且幂等可重跑。
 *
 * 类名与 v1 的 service 不同（v1 在 ReptileCallService 里），但为避免与未来可能出现的
 * 同名类相撞，bean 名仍显式写成 stockCodeNameSyncServiceV2。
 */
@Service("stockCodeNameSyncServiceV2")
class StockCodeNameSyncService(
    private val akshareClient: AkshareClient,
    private val stockCodeNameMapper: StockCodeNameMapper
) {

    private val log = logger()

    /**
     * 单机互斥标记：整表同步一次拉五千多条、写十几批 SQL，重复触发只会放大上游压力。
     *
     * 刻意用**独立**的标记而不是复用 v1 的：v1 与 v2 是两张表、两个上游接口，
     * 同时跑互不干扰，没有互相阻塞的理由。仅对单实例有效，多实例部署要换分布式锁。
     */
    private val syncing = AtomicBoolean(false)

    /**
     * 全量同步 tushare 口径的股票基础信息。
     *
     * 上游返回的是全量快照而不是增量，所以「更新」靠 upsert：
     * ts_code 不存在则新增、已存在则覆盖其余 16 个字段，本次没返回的旧代码保持不动。
     * 空表和有数据走同一套 SQL，不需要额外判断分支。
     */
    fun syncStockList(): SyncResult {
        if (!syncing.compareAndSet(false, true)) {
            throw BizException.conflict("股票列表(v2)同步正在执行中，请稍后再试")
        }
        try {
            val start = System.currentTimeMillis()

            // 1) 拉取：原样接收，本轮不做任何字段值转换
            val raw = akshareClient.getStockBasicList()

            // 2) 只做「能不能入库」的过滤 + 按 ts_code 去重。
            //    去重是必须的：一批 INSERT 里出现两个相同唯一键会互相覆盖，
            //    且 MySQL 对同批重复键的处理依赖顺序，结果不可预期。
            val rows = raw.asSequence()
                .map { it.tsCode?.trim().orEmpty() to it }
                .filter { (tsCode, item) -> tsCode.isNotEmpty() && !item.symbol.isNullOrBlank() && !item.name.isNullOrBlank() }
                .distinctBy { (tsCode, _) -> tsCode }
                .map { (tsCode, it) ->
                    StockCodeNameEntity(
                        tsCode = tsCode,
                        symbol = it.symbol.orEmpty(),
                        name = it.name.orEmpty(),
                        area = it.area,
                        industry = it.industry,
                        fullname = it.fullname,
                        enname = it.enname,
                        cnspell = it.cnspell,
                        market = it.market,
                        exchange = it.exchange,
                        currType = it.currType,
                        listStatus = it.listStatus,
                        listDate = it.listDate,
                        delistDate = it.delistDate,
                        isHs = it.isHs,
                        actName = it.actName,
                        actEntType = it.actEntType
                    )
                }
                .toList()

            log.info("股票列表(v2)整形完成 raw={} 可入库={} 跳过={}", raw.size, rows.size, raw.size - rows.size)

            // 3) 空数据保护：上游抽风返回空时直接返回，绝不往下走（避免空库被当成「同步成功」）
            if (rows.isEmpty()) {
                log.warn("上游返回空股票列表(v2)，跳过落库 raw={}", raw.size)
                return SyncResult(
                    total = raw.size,
                    saved = 0,
                    skipped = raw.size,
                    batches = 0,
                    costMs = System.currentTimeMillis() - start
                )
            }

            // 4) 分批落库：500 条一批，单批 SQL 约 40KB（17 列），远低于 max_allowed_packet
            val batches = rows.chunked(UPSERT_BATCH_SIZE)
            var affected = 0
            batches.forEachIndexed { idx, batch ->
                affected += stockCodeNameMapper.upsertBatch(batch)
                log.info("股票列表(v2)落库批次 {}/{} size={}", idx + 1, batches.size, batch.size)
            }

            val cost = System.currentTimeMillis() - start
            // affected 只适合放日志：MySQL 对 ON DUPLICATE KEY UPDATE 的计数是
            // 新增 1 / 更新 2 / 值未变 0，不能当「写入条数」用（与 v1 口径一致）。
            // 顺手数一遍表内总数：排查「同步了 5400 条但表里只有 3000 条」这类问题时，
            // 这一行比翻批次日志快得多（表只有几千行，COUNT(*) 代价可忽略）。
            log.info(
                "股票列表(v2)落库完成 total={} saved={} skipped={} batches={} affected={} table_rows={} cost={}ms",
                raw.size, rows.size, raw.size - rows.size, batches.size, affected,
                stockCodeNameMapper.countAll(), cost
            )
            return SyncResult(
                total = raw.size,
                saved = rows.size,
                skipped = raw.size - rows.size,
                batches = batches.size,
                costMs = cost
            )
        } finally {
            syncing.set(false)
        }
    }

    private companion object {
        /** 单批写入条数，配合 JDBC 的 rewriteBatchedStatements=true 生效 */
        const val UPSERT_BATCH_SIZE = 500
    }
}
