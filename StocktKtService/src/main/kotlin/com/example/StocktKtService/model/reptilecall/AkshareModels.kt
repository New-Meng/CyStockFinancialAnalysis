package com.example.StocktKtService.model.reptilecall

import com.fasterxml.jackson.annotation.JsonProperty

/**
 * 三方 GET /api/v1/stocks/get-stock-list 的响应包装。
 *
 * 实测真实结构：
 * {"code":0,"msg":"获取股票列表成功","data":{"items":[...],"total":5658}}
 *
 * 两个容易踩的点：
 * 1. data 是对象，数组在 data.items 里，不是直接给数组；
 * 2. 成功标志是 code == 0，不是 HTTP 200 也不是业务码 200。
 *
 * 这组类是「爬虫调用」域的三方报文模型，只用于 AkshareClient 反序列化，
 * 不对外暴露；对外出参一律用同包下的 StockCodeMapNameResult。
 */
data class AkshareStockListResponse(
    @JsonProperty("code") val code: Int? = null,
    @JsonProperty("msg") val msg: String? = null,
    @JsonProperty("data") val data: AkshareStockListData? = null
)

/** data 层级：items 是股票数组，total 是总条数 */
data class AkshareStockListData(
    @JsonProperty("items") val items: List<AkshareStockItem>? = null,
    @JsonProperty("total") val total: Int? = null
)

/** 三方原始结构，只用于接收，不对外暴露 */
data class AkshareStockItem(
    @JsonProperty("code") val code: String = "",
    @JsonProperty("name") val name: String = "",
    @JsonProperty("type") val type: String = "",
    // 交易所英文代码，和名称
    @JsonProperty("bourse") val bourse: String = "",
    @JsonProperty("bourse_name") val bourseName: String = ""
)
