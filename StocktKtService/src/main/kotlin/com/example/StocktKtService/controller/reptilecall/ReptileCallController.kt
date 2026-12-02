package com.example.StocktKtService.controller.reptilecall

import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.service.reptilecall.ReptileCallService
import com.example.StocktKtService.service.reptilecall.StockDataSyncService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate

/**
 * 爬虫服务调用入口：只做路由，业务逻辑全在 service 层。
 *
 * 返回值是业务对象，HTTP 响应体由 GlobalResponseAdvice 自动包成 ApiResult，
 * 所以这里不出现 code / success 之类的字段。
 *
 * 为什么同步类接口全是 POST：它们有写库副作用，不满足 GET 的安全/幂等语义，
 * 浏览器预取、代理缓存、链接预览都可能误触发一次真实爬虫请求。
 * 入参用 query 参数而不是 body，是为了让这些「查一只股票」的调用可以直接在
 * Swagger / 浏览器地址栏里拼出来联调。
 */
@Tag(name = "爬虫服务调用", description = "调用 Python akshare 爬虫服务，爬取股票数据并幂等落库")
@RestController
@RequestMapping("/api/v1/reptile")
class ReptileCallController(
    private val reptileCallService: ReptileCallService,
    private val stockDataSyncService: StockDataSyncService
) {

    @Operation(
        summary = "查询单个股票的主营信息",
        description = "调用 akshare 服务查询单只股票的主营业务信息；当前为 mock 阶段，data 固定返回 true"
    )
    @GetMapping("/single-stock")
    fun singleStock(): Boolean = reptileCallService.querySingleStock()

    /**
     * 全量同步股票代码名称映射到本地库。
     */
    @Operation(
        summary = "全量同步 AB 股代码名称映射",
        description = "调用 akshare 的 /get-stock-list 拉取全量名单，按 code 幂等写入 stock_code_name，返回同步统计"
    )
    @PostMapping("/sync-stock-list")
    fun syncStockList(): SyncResult = reptileCallService.syncStockList()

    @Operation(
        summary = "同步股东户数",
        description = "调用三方 /get-shareholder-total 拉取该股票全部历史股东户数，" +
            "按 (code, end_date) 幂等写入 stock_shareholder_total"
    )
    @PostMapping("/sync-shareholder-total")
    fun syncShareholderTotal(
        @Parameter(description = "股票代码，支持 600519 / sh600519 / 600519.SH", required = true, example = "600519")
        @RequestParam("symbol") symbol: String
    ): SyncResult = stockDataSyncService.syncShareholderTotal(symbol)

    @Operation(
        summary = "同步指定区间的日线行情",
        description = "调用三方 /get-stock-price 拉取该股票在区间内的日线行情，" +
            "按 (code, trade_date, adjust) 幂等写入 stock_price_daily"
    )
    @PostMapping("/sync-stock-price")
    fun syncStockPrice(
        @Parameter(description = "股票代码，支持 600519 / sh600519 / 600519.SH", required = true, example = "600519")
        @RequestParam("symbol") symbol: String,

        @Parameter(description = "开始日期，格式 yyyy-MM-dd；不传由三方默认成当天", example = "2025-01-01")
        @RequestParam("startDate", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        startDate: LocalDate?,

        @Parameter(description = "结束日期，格式 yyyy-MM-dd；不传由三方默认成当天", example = "2025-12-31")
        @RequestParam("endDate", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        endDate: LocalDate?,

        @Parameter(description = "复权方式：不传=不复权，qfq=前复权，hfq=后复权", example = "")
        @RequestParam("adjust", required = false, defaultValue = "") adjust: String
    ): SyncResult = stockDataSyncService.syncStockPrice(symbol, startDate, endDate, adjust)

    @Operation(
        summary = "同步关键指标（按报告期）",
        description = "调用三方 /stock-data-single 拉取该股票的关键指标长表，" +
            "按 (code, report_date, metric_name) 幂等写入 stock_financial_indicator"
    )
    @PostMapping("/sync-stock-indicator")
    fun syncStockIndicator(
        @Parameter(description = "股票代码，支持 600519 / sh600519 / 600519.SH", required = true, example = "600519")
        @RequestParam("symbol") symbol: String
    ): SyncResult = stockDataSyncService.syncStockIndicator(symbol)

    @Operation(
        summary = "同步历史分红",
        description = "调用三方 /get-share-out-bonus 拉取该股票全部历史分红明细，" +
            "按 (code, report_period) 幂等写入 stock_share_out_bonus"
    )
    @PostMapping("/sync-share-out-bonus")
    fun syncShareOutBonus(
        @Parameter(description = "股票代码，支持 600519 / sh600519 / 600519.SH", required = true, example = "600519")
        @RequestParam("symbol") symbol: String
    ): SyncResult = stockDataSyncService.syncShareOutBonus(symbol)
}
