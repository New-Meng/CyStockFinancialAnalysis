package com.example.StocktKtService.controller.reptilecall

import com.example.StocktKtService.model.reptilecallModel.StockCodeMapNameResult
import com.example.StocktKtService.service.reptilecall.ReptileCallService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 爬虫服务调用入口：只做路由，业务逻辑全在 ReptileCallService。
 *
 * 返回值是业务对象（当前是 Boolean），HTTP 响应体由 GlobalResponseAdvice
 * 自动包成 ApiResult，所以这里不出现 code / success 之类的字段。
 */
@Tag(name = "爬虫服务调用", description = "调用 Python akshare 爬虫服务，爬取股票数据")
@RestController
@RequestMapping("/api/v1/reptile")
class ReptileCallController(
    private val reptileCallService: ReptileCallService
) {

    @Operation(
        summary = "查询单个股票的主营信息",
        description = "调用 akshare 服务查询单只股票的主营业务信息；当前为 mock 阶段，data 固定返回 true"
    )
    @GetMapping("/single-stock")
    fun singleStock(): Boolean = reptileCallService.querySingleStock()

    @Operation(
        summary = "调用 /get-stock-list 查询AB股名称代码映射列表"
    )
    @GetMapping("/sync-stock-list")
    fun ayncStockList(): List<StockCodeMapNameResult> = reptileCallService.getStockCodeMapNameList()
}
