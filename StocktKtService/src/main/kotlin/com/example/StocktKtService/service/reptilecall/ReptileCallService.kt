package com.example.StocktKtService.service.reptilecall

import com.example.StocktKtService.client.AkshareClient
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecallModel.ReptileCallMockData
import com.example.StocktKtService.model.reptilecallModel.StockCodeMapNameResult

import com.example.StocktKtService.mybatis.entity.reptilecall.StockCodeNameEntity
import com.example.StocktKtService.mybatis.mapper.reptilecall.StockCodeNameMapper


import org.springframework.stereotype.Service

/**
 * 爬虫服务调用：本服务不直接爬数据，只把请求转发给 Python akshare 服务并做结果整形。
 *
 * 逻辑再薄也单独成类，保持「Controller 只做路由、Service 只做组装」的分层约定：
 * 以后要加 HTTP 调用、超时重试、返回字段转换，只改这个类，Controller 一行不动。
 */
@Service
class ReptileCallService(
    private val AkshareClient: AkshareClient,
    private val stockCodeNameMapper: StockCodeNameMapper
) {

    private val log = logger()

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

    fun getStockCodeMapNameList(): List<StockCodeMapNameResult> {
        // 1) 拉取 + 整形：你现有逻辑，一行不动
        val raw = AkshareClient.getStockList()
        val result = raw.asSequence()
            .filter { it.code.isNotBlank() && it.name.isNotBlank() }
            .map { StockCodeMapNameResult(it.code.trim(), it.name.trim(), it.type.trim().uppercase()) }
            .distinctBy { it.code }
            .toList()
        log.info("股票列表整形完成 raw={} result={}", raw.size, result.size)

        // 2) 空数据保护：上游抽风返回空时，绝不能往下走
        if (result.isEmpty()) {
            log.warn("akshare 返回空列表，跳过落库")
            return emptyList()
        }

        // 3) 分批落库：一次 INSERT 拼 5658 行会顶到 max_allowed_packet
        val batches = result.chunked(500)          // ② 分批
        batches.forEachIndexed { idx, batch ->
            val affected = stockCodeNameMapper.upsertBatch(   // ③ 批量 upsert
                batch.map { StockCodeNameEntity(code = it.code, name = it.name, type = it.type) }
            )
            log.info("落库批次 {}/{} size={} affected={}", idx + 1, batches.size, batch.size, affected)
        }
        log.info("股票列表落库完成 size={} batches={}", result.size, batches.size)

        return result        // ④ 返回值：见下面第五节，建议换掉
    }
}
