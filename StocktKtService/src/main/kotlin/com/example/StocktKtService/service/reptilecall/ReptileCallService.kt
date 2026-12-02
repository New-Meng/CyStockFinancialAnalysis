package com.example.StocktKtService.service.reptilecall

import com.example.StocktKtService.client.AkshareClient
import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecall.ReptileCallMockData
import com.example.StocktKtService.model.reptilecall.StockCodeMapNameResult
import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.mybatis.entity.reptilecall.StockCodeNameEntity
import com.example.StocktKtService.mybatis.mapper.reptilecall.StockCodeNameMapper
import org.springframework.stereotype.Service
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 爬虫服务调用：本服务不直接爬数据，只把请求转发给 Python akshare 服务、
 * 做结果整形，并把结果幂等写入本地库。
 *
 * 逻辑再薄也单独成类，保持「Controller 只做路由、Service 只做组装」的分层约定：
 * 以后要加 HTTP 调用、超时重试、返回字段转换，只改这个类，Controller 一行不动。
 */
@Service
class ReptileCallService(
    private val akshareClient: AkshareClient,
    private val stockCodeNameMapper: StockCodeNameMapper
) {

    private val log = logger()

    /**
     * 单机互斥标记：整表同步是重操作（一次拉 5000+ 条、写十几批 SQL），
     * 重复触发没有意义，只会放大上游和数据库压力。
     * 仅对单实例有效；将来多实例部署要换成分布式锁。
     */
    private val syncing = AtomicBoolean(false)

    /**
     * 查询单个股票的主营信息。
     *
     * mock 阶段直接返回固定值 true，用于验证「路由 → 分层 → 统一响应」这条链路是否打通。
     * 接通 akshare 后，这里换成真实的 HTTP 调用，出参换成 ReptileSingleStockResult。
     */
    fun querySingleStock(): Boolean {
        val result = ReptileCallMockData.SINGLE_STOCK_SUCCESS
        log.info("查询个股主营信息（mock） result={}", result)
        return result
    }

    /**
     * 全量同步 AB 股代码名称映射。
     *
     * 上游每次返回的是全量快照而不是增量，所以「增量更新」靠 upsert 实现：
     * code 不存在则新增、已存在则更新 name/type、本次没返回的旧代码保持不动。
     * 空表和有数据走同一套 SQL，不需要额外判断分支。
     *
     * 注意：本方法刻意不加 @Transactional —— 内部有读超时 20s 的 HTTP 调用，
     * 一旦包进事务，一个请求就会占住一个数据库连接最长 20 秒，
     * Hikari 池只有 10 个连接，几个并发就能把整站拖垮。
     * 而每批 upsert 是单条 multi-values INSERT，本身原子，且幂等可重跑，不需要跨批事务。
     */
    fun syncStockList(): SyncResult {
        if (!syncing.compareAndSet(false, true)) {
            throw BizException.conflict("股票列表同步正在执行中，请稍后再试")
        }
        try {
            val start = System.currentTimeMillis()

            // 1) 拉取 + 整形：过滤空值、去首尾空格、统一大小写、按 code 去重
            val raw = akshareClient.getStockList()
            val result = raw.asSequence()
                .filter { it.code.isNotBlank() && it.name.isNotBlank() }
                .map {
                    StockCodeMapNameResult(
                        code = it.code.trim(),
                        name = it.name.trim(),
                        type = it.type.trim().uppercase(),
                        // 交易所代码统一小写（sh / sz / bj），避免上游哪天返回 SH 造成同义不同值
                        bourse = it.bourse.trim().lowercase(),
                        bourseName = it.bourseName.trim()
                    )
                }
                .distinctBy { it.code }
                .toList()
            log.info("股票列表整形完成 raw={} result={}", raw.size, result.size)

            // 2) 空数据保护：上游抽风返回空时直接返回，绝不往下走
            if (result.isEmpty()) {
                log.warn("akshare 返回空股票列表，跳过落库")
                return SyncResult(
                    total = raw.size,
                    saved = 0,
                    skipped = raw.size,
                    batches = 0,
                    costMs = System.currentTimeMillis() - start
                )
            }

            // 3) 分批落库：500 条一批，单批 SQL 约 30KB，远低于 max_allowed_packet
            val batches = result.chunked(UPSERT_BATCH_SIZE)
            var affected = 0
            batches.forEachIndexed { idx, batch ->
                affected += stockCodeNameMapper.upsertBatch(
                    batch.map {
                        StockCodeNameEntity(
                            code = it.code,
                            name = it.name,
                            type = it.type,
                            bourse = it.bourse,
                            bourseName = it.bourseName
                        )
                    }
                )
                log.info("落库批次 {}/{} size={}", idx + 1, batches.size, batch.size)
            }

            val cost = System.currentTimeMillis() - start
            // affected 不能当「写入条数」用：MySQL 对 ON DUPLICATE KEY UPDATE 的计数是
            // 新增 1 / 更新 2 / 未变 0，只适合放日志。
            log.info(
                "股票列表落库完成 total={} saved={} batches={} affected={} cost={}ms",
                raw.size, result.size, batches.size, affected, cost
            )
            return SyncResult(
                total = raw.size,
                saved = result.size,
                skipped = raw.size - result.size,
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
