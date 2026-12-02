package com.example.StocktKtService.client

import com.example.StocktKtService.common.config.AkShareProperties
import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecall.AkshareResponse
import com.example.StocktKtService.model.reptilecall.AkshareShareOutBonusData
import com.example.StocktKtService.model.reptilecall.AkshareShareOutBonusResponse
import com.example.StocktKtService.model.reptilecall.AkshareShareholderTotalData
import com.example.StocktKtService.model.reptilecall.AkshareShareholderTotalResponse
import com.example.StocktKtService.model.reptilecall.AkshareStockItem
import com.example.StocktKtService.model.reptilecall.AkshareStockListResponse
import com.example.StocktKtService.model.reptilecall.AkshareStockPriceData
import com.example.StocktKtService.model.reptilecall.AkshareStockPriceResponse
import com.example.StocktKtService.model.reptilecall.AkshareStockQuoteData
import com.example.StocktKtService.model.reptilecall.AkshareStockQuoteResponse
import org.springframework.core.ParameterizedTypeReference
import org.springframework.http.HttpMethod
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpStatusCodeException
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestTemplate
import org.springframework.web.util.UriComponentsBuilder

/**
 * Python 爬虫服务的 HTTP 客户端：只负责发请求、判业务码、把异常翻成 BizException。
 *
 * 整形、过滤、落库都不在这里，全部在 service 层 —— 这个类改动的理由只应该有两种：
 * 三方接口路径/入参变了，或者三方的错误语义变了。
 */
@Component
class AkshareClient(
    private val restTemplate: RestTemplate,
    private val props: AkShareProperties
) {
    private val log = logger()

    companion object {
        /** 三方接口路径，与 base-url 拼成完整地址 */
        private const val STOCK_LIST_PATH = "/api/v1/stocks/get-stock-list"
        private const val SHAREHOLDER_TOTAL_PATH = "/api/v1/stocks/get-shareholder-total"
        private const val STOCK_PRICE_PATH = "/api/v1/stocks/get-stock-price"
        private const val STOCK_QUOTE_PATH = "/api/v1/stocks/stock-data-single"
        private const val SHARE_OUT_BONUS_PATH = "/api/v1/stocks/get-share-out-bonus"

        /** 三方的成功码是 0，不是 200 */
        private const val SUCCESS_CODE = 0

        /**
         * 三方用 400 表示「参数问题」（代码不是 6 位数字、号段无法判定属于哪个交易所），
         * 这类错误是调用方的问题，不该按「上游挂了」返回 502。
         */
        private const val UPSTREAM_BAD_REQUEST_STATUS = 400
        private const val UPSTREAM_BAD_REQUEST_MESSAGE = "股票代码不正确或暂不支持该市场，请检查后重试"
    }

    /** 全量股票代码名称列表，一次 5000+ 条 */
    fun getStockList(): List<AkshareStockItem> =
        fetch(
            path = STOCK_LIST_PATH,
            params = emptyMap(),
            type = object : ParameterizedTypeReference<AkshareStockListResponse>() {},
            label = "股票列表"
        ).data?.items ?: emptyList()

    /** 单只股票的股东户数历史（按统计截止日倒序） */
    fun getShareholderTotal(symbol: String): AkshareShareholderTotalData =
        fetchRequired(
            path = SHAREHOLDER_TOTAL_PATH,
            params = mapOf("symbol" to symbol),
            type = object : ParameterizedTypeReference<AkshareShareholderTotalResponse>() {},
            label = "股东户数"
        ) { it.data }

    /**
     * 单只股票在指定区间的日线行情。
     *
     * @param startDate 开始日期，ISO 格式 yyyy-MM-dd；null 表示由三方默认成当天
     * @param endDate 结束日期，ISO 格式 yyyy-MM-dd；null 表示由三方默认成当天
     * @param adjust 复权方式：空字符串不复权 / qfq 前复权 / hfq 后复权
     */
    fun getStockPrice(
        symbol: String,
        startDate: String?,
        endDate: String?,
        adjust: String
    ): AkshareStockPriceData =
        fetchRequired(
            path = STOCK_PRICE_PATH,
            params = mapOf(
                "symbol" to symbol,
                "start_date" to startDate,
                "end_date" to endDate,
                "adjust" to adjust
            ),
            type = object : ParameterizedTypeReference<AkshareStockPriceResponse>() {},
            label = "股价"
        ) { it.data }

    /** 单只股票按报告期的关键指标长表 */
    fun getStockQuote(symbol: String): AkshareStockQuoteData =
        fetchRequired(
            path = STOCK_QUOTE_PATH,
            params = mapOf(
                "symbol" to symbol,
                // 元信息（数据来源说明）不落库，明确关掉，少传一段无用报文
                "include_meta" to "false"
            ),
            type = object : ParameterizedTypeReference<AkshareStockQuoteResponse>() {},
            label = "关键指标"
        ) { it.data }

    /** 单只股票的历史分红明细 */
    fun getShareOutBonus(symbol: String): AkshareShareOutBonusData =
        fetchRequired(
            path = SHARE_OUT_BONUS_PATH,
            params = mapOf("symbol" to symbol),
            type = object : ParameterizedTypeReference<AkshareShareOutBonusResponse>() {},
            label = "分红数据"
        ) { it.data }

    /**
     * 取 data 非空的接口调用。
     *
     * 三方 code=0 但 data 为 null 属于报文异常（正常情况下不会出现），
     * 这里统一翻成上游错误，避免 service 层每处都写一遍空判断。
     */
    private fun <T : AkshareResponse, D> fetchRequired(
        path: String,
        params: Map<String, Any?>,
        type: ParameterizedTypeReference<T>,
        label: String,
        dataOf: (T) -> D?
    ): D = dataOf(fetch(path, params, type, label))
        ?: throw BizException.upstreamError("${label}获取失败，请稍后重试")

    /**
     * 统一调用骨架：拼 URL → GET → 判 code → 日志 → 异常翻译。
     *
     * 三方的 code / msg 只进日志，不拼进对外文案（避免把上游内部细节暴露给调用方）。
     */
    private fun <T : AkshareResponse> fetch(
        path: String,
        params: Map<String, Any?>,
        type: ParameterizedTypeReference<T>,
        label: String
    ): T {
        val url = buildUrl(path, params)
        val start = System.currentTimeMillis()
        return try {
            val body = restTemplate.exchange(url, HttpMethod.GET, null, type).body
                ?: throw BizException.upstreamError("${label}获取失败，请稍后重试")
            if (body.code != SUCCESS_CODE) {
                log.error("akshare {} 业务失败 code={} msg={}", path, body.code, body.msg)
                throw BizException.upstreamError("${label}获取失败，请稍后重试")
            }
            log.info("akshare {} 成功 cost={}ms", path, System.currentTimeMillis() - start)
            body
        } catch (e: HttpStatusCodeException) {
            if (e.rawStatusCode == UPSTREAM_BAD_REQUEST_STATUS) {
                // 400 是可预期的入参问题，记 WARN 不打堆栈：股票代码传错的量级可能很高
                log.warn("akshare {} 参数被三方拒绝 status=400 body={}", path, e.responseBodyAsString)
                throw BizException.badRequest(UPSTREAM_BAD_REQUEST_MESSAGE)
            }
            log.error(
                "akshare {} 三方返回错误 status={} body={}",
                path, e.rawStatusCode, e.responseBodyAsString, e
            )
            throw BizException.upstreamError("${label}服务返回错误，请稍后重试", e)
        } catch (e: ResourceAccessException) {
            log.error(
                "akshare {} 网络异常 url={} cost={}ms",
                path, url, System.currentTimeMillis() - start, e
            )
            throw BizException.upstreamError("${label}服务连接失败，请稍后重试", e)
        } catch (e: RestClientException) {
            log.error(
                "akshare {} 调用异常 url={} cost={}ms",
                path, url, System.currentTimeMillis() - start, e
            )
            throw BizException.upstreamError("${label}服务暂不可用，请稍后重试", e)
        }
    }

    /**
     * 拼 URL。
     *
     * 空字符串参数刻意不拼：三方的 adjust 默认值就是 ""，少一个空参数少一类编码问题
     * （"?adjust=" 在某些代理上会被吞掉、有时又会被当成 null）。
     */
    private fun buildUrl(path: String, params: Map<String, Any?>): String {
        val builder = UriComponentsBuilder.fromHttpUrl(props.baseUrl.trimEnd('/') + path)
        params.forEach { (key, value) ->
            val text = value?.toString()
            if (!text.isNullOrEmpty()) {
                builder.queryParam(key, text)
            }
        }
        return builder.build().encode().toUriString()
    }
}
