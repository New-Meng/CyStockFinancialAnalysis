package com.example.StocktKtService.service.reptilecall

import com.example.StocktKtService.client.AkshareClient
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecallModel.ReptileCallMockData
import com.example.StocktKtService.model.reptilecallModel.StockCodeMapNameResult
import org.springframework.stereotype.Service

/**
 * 爬虫服务调用：本服务不直接爬数据，只把请求转发给 Python akshare 服务并做结果整形。
 *
 * 逻辑再薄也单独成类，保持「Controller 只做路由、Service 只做组装」的分层约定：
 * 以后要加 HTTP 调用、超时重试、返回字段转换，只改这个类，Controller 一行不动。
 */
@Service
class ReptileCallService(
    private val AkshareClient: AkshareClient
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
        val raw = AkshareClient.getStockList()
        val result = raw.asSequence()
            .filter { it.code.isNotBlank() && it.name.isNotBlank() }
            .map {
                StockCodeMapNameResult(
                    code = it.code.trim(),
                    name = it.name.trim(),
                    type = it.type.trim().uppercase()
                )
            }
            .distinctBy { it.code }
            .toList()
        log.info("股票列表整形完成 raw={} result={}", raw.size, result.size)
        return result
    }
}
