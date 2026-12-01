package com.example.StocktKtService.model.reptilecallModel

import io.swagger.v3.oas.annotations.media.Schema
import javax.validation.constraints.NotBlank

/**
 * 爬虫接口的 mock 数据源（与 controller/reptilecall 目录镜像）。
 *
 * 当前 Python akshare 服务还没接通，出参只是一个布尔占位值，没有 DTO 可写，
 * 所以把 mock 值集中放在这里，Service 只依赖这一处，改数据不用翻业务代码。
 *
 * 接通真实服务后的替换步骤：
 * 1. 在本包新建 ReptileSingleStockResult（data class，字段对齐 akshare 的返回）；
 * 2. 把 ReptileCallService 的返回类型从 Boolean 换成该 DTO；
 * 3. 删除本文件。
 * Controller 的签名与包装逻辑都不用动：业务对象仍由 GlobalResponseAdvice 统一包成 ApiResult。
 */
object ReptileCallMockData {

    /** 单个股票主营信息查询的 mock 结果：固定 true */
    const val SINGLE_STOCK_SUCCESS: Boolean = true
}

// 股票映射列表
@Schema(description = "股票列表项")
data class StockCodeMapNameResult(
    @get:Schema(description = "股票代码", example = "600519") val code: String,
    @get:Schema(description = "股票名称", example = "贵州茅台") val name: String,
    @get:Schema(description = "股票类型", example = "A") val type: String,
)

// 单个股票查询入参
@Schema(description = "股票列表查询入参")
data class StockQueryParams(
    @field:NotBlank(message = "关键词不能为空")
    @get:Schema(description = "股票代码或名称", required = true, example = "600519")
    val symbol: String? = null,
)

// 单个股票主要信息查询 返回参数
@Schema(description = "单个股票主要信息")
data class StockMainInfoResult(
    @get:Schema(description = "主营收入", example = "10001.00") val aaa: String
)
