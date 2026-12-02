package com.example.StocktKtService.client

import com.example.StocktKtService.common.config.AkShareProperties
import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecall.AkshareStockItem
import com.example.StocktKtService.model.reptilecall.AkshareStockListResponse
import org.springframework.core.ParameterizedTypeReference
import org.springframework.http.HttpMethod
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpStatusCodeException
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestTemplate

@Component
class AkshareClient(
    private val restTemplate: RestTemplate,
    private val props: AkShareProperties
) {
    private val log = logger()

    companion object {
        /** 三方接口路径，与 base-url 拼成完整地址 */
        private const val STOCK_LIST_PATH = "/api/v1/stocks/get-stock-list"

        /** 三方的成功码是 0，不是 200 */
        private const val SUCCESS_CODE = 0
    }

    fun getStockList(): List<AkshareStockItem> {
        val url = props.baseUrl.trimEnd('/') + STOCK_LIST_PATH
        val start = System.currentTimeMillis()
        return try {
            val resp = restTemplate.exchange(
                url,
                HttpMethod.GET,
                null,
                object : ParameterizedTypeReference<AkshareStockListResponse>() {}
            )
            val body = resp.body
            if (body == null || body.code != SUCCESS_CODE) {
                // 三方的 code / msg 只进日志，不拼进对外文案（避免把上游内部细节暴露给调用方）
                log.error("akshare {} 业务失败 code={} msg={}", STOCK_LIST_PATH, body?.code, body?.msg)
                throw BizException.upstreamError("股票列表获取失败，请稍后重试")
            }
            val items = body.data?.items ?: emptyList()
            log.info(
                "akshare {} 成功 cost={}ms size={} total={}",
                STOCK_LIST_PATH, System.currentTimeMillis() - start, items.size, body.data?.total
            )
            items
        } catch (e: HttpStatusCodeException) {
            log.error(
                "akshare {} 三方返回错误 status={} body={}",
                STOCK_LIST_PATH, e.rawStatusCode, e.responseBodyAsString, e
            )
            throw BizException.upstreamError("股票列表服务返回错误，请稍后重试", e)
        } catch (e: ResourceAccessException) {
            log.error(
                "akshare {} 网络异常 url={} cost={}ms",
                STOCK_LIST_PATH, url, System.currentTimeMillis() - start, e
            )
            throw BizException.upstreamError("股票列表服务连接失败，请稍后重试", e)
        } catch (e: RestClientException) {
            log.error(
                "akshare {} 调用异常 url={} cost={}ms",
                STOCK_LIST_PATH, url, System.currentTimeMillis() - start, e
            )
            throw BizException.upstreamError("股票列表服务暂不可用，请稍后重试", e)
        }
    }
}
