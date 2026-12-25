package com.example.StocktKtService.controller.reptilecallv2.query

import com.example.StocktKtService.common.model.PageResult
import com.example.StocktKtService.model.reptilecallv2.query.StockBasicItem
import com.example.StocktKtService.model.reptilecallv2.query.StockChartData
import com.example.StocktKtService.service.reptilecallv2.query.StockChartService
import com.example.StocktKtService.service.reptilecallv2.query.StockQueryService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * v2 股票查询接口：只读查询 stock_code_name_v2，与同步任务接口（路径前缀 /sync-task）、
 * 同步调用接口（路径前缀 /sync-xxx）在 Swagger 分组与包结构上都分开。
 *
 * 包结构约定：v2 下按领域拆子包 ——
 *  - controller/reptilecallv2/task/：同步任务接口（Tag「全量同步任务-v2」）
 *  - controller/reptilecallv2/query/：股票查询接口（Tag「股票查询-v2」）
 *  - controller/reptilecallv2/ 根：单次同步调用接口（Tag「爬虫服务调用-v2」）
 *
 * 参数用 query 参数（与项目其它接口一致，不是 JSON body）；分页入参/出参复用公共 PageQuery / PageResult。
 */
@Tag(name = "股票查询-v2", description = "v2 股票只读查询：股票基础信息分页（stock_code_name_v2）与单只股票图表聚合数据，与同步任务接口、同步调用接口分组独立")
@RestController("stockQueryControllerV2")
@RequestMapping("/api/v2/reptile/stock")
class StockQueryController(
    private val stockQueryService: StockQueryService,
    private val stockChartService: StockChartService
) {

    @Operation(
        summary = "分页查询股票列表（v2）",
        operationId = "listStockBasicV2",
        description = "按条件分页查询 stock_code_name_v2，按 ts_code 升序返回。" +
            "symbol 按不带后缀的股票代码精确匹配（入参带 '.' 时改按 ts_code 精确匹配，兼容 600519.SH）；" +
            "name / area / industry / actEntType 为包含匹配（LIKE '%值%'，传空串视为不过滤）；" +
            "page 从 1 开始默认 1，size 默认 20、范围 1~100；" +
            "响应为通用分页结构：total / page / size / pages / items"
    )
    @GetMapping("/list")
    fun list(
        @Parameter(description = "股票代码（不带后缀，精确匹配）；兼容带后缀的 ts_code", example = "600519")
        @RequestParam("symbol", required = false) symbol: String?,

        @Parameter(description = "股票名称（包含匹配）", example = "茅台")
        @RequestParam("name", required = false) name: String?,

        @Parameter(description = "地区（包含匹配）", example = "贵州")
        @RequestParam("area", required = false) area: String?,

        @Parameter(description = "所属行业（包含匹配）", example = "白酒")
        @RequestParam("industry", required = false) industry: String?,

        @Parameter(description = "实控人企业性质（包含匹配，对应列 act_ent_type）", example = "地方国有企业")
        @RequestParam("actEntType", required = false) actEntType: String?,

        @Parameter(description = "页码，从 1 开始，默认 1", example = "1")
        @RequestParam("page", required = false) page: Int?,

        @Parameter(description = "每页条数，默认 20，范围 1~100", example = "20")
        @RequestParam("size", required = false) size: Int?
    ): PageResult<StockBasicItem> = stockQueryService.list(symbol, name, area, industry, actEntType, page, size)

    @Operation(
        summary = "查询单只股票图表聚合数据（v2）",
        operationId = "getStockChartV2",
        description = "按股票代码一次返回四块数据，前端用 priceSeries 作基准 X 轴直接喂 ECharts：" +
            "priceSeries（stock_price_daily_v2 每日收盘价，不复权，也可作为副轴指标数据源）、" +
            "dividends（stock_share_out_bonus_v2 仅 div_proc='实施'，按除权除息日筛区间）、" +
            "shareholders（stock_shareholder_total_v2 股东户数，按报告期末筛区间）、" +
            "indicators（stock_financial_indicator_v2 关键指标，只返回 metrics 指定的列）。" +
            "每个非价格点都带原始日期（分红为 rawDate；股东户数/指标为 endDate + annDate）与对齐后日期 alignDate：" +
            "alignDate 是已对齐到基准交易日序列的日期" +
            "（END=不晚于原始日期的最近交易日；ANN=不早于公告日的第一个交易日，ann_date 缺失回退报告期末；" +
            "分红固定按除权除息日向下取整），前端直接按 alignDate 关联 tradeDate 即可，无需自己处理非交易日。" +
            "日期支持 yyyy-MM-dd / yyyyMMdd；startDate 不传默认 endDate 往前 3 年，endDate 不传默认今天；" +
            "metrics 为逗号分隔的指标列名（snake_case 白名单，最多 20 个，不传取默认 eps,roe,netprofit_yoy,debt_to_assets）。" +
            "注意：close 是不复权价，分红除权日会自然跳空；表内无开高低收，不能画 K 线。"
    )
    @GetMapping("/chart")
    fun chart(
        @Parameter(description = "股票代码，支持不带后缀或带后缀（600519 / 600519.SH，大小写不敏感）", example = "600519.SH")
        @RequestParam("tsCode", required = false) tsCode: String?,

        @Parameter(description = "起始日期：yyyy-MM-dd 或 yyyyMMdd；不传默认 endDate 往前 3 年", example = "2023-01-01")
        @RequestParam("startDate", required = false) startDate: String?,

        @Parameter(description = "结束日期：yyyy-MM-dd 或 yyyyMMdd；不传默认今天", example = "2026-12-25")
        @RequestParam("endDate", required = false) endDate: String?,

        @Parameter(
            description = "关键指标字段，逗号分隔，取 stock_financial_indicator_v2 的指标列名（snake_case），最多 20 个；" +
                "不传默认 eps,roe,netprofit_yoy,debt_to_assets；传白名单外的名字返回 400",
            example = "eps,roe,netprofit_yoy,debt_to_assets"
        )
        @RequestParam("metrics", required = false) metrics: String?,

        @Parameter(
            description = "股东户数/关键指标的落位口径：END（默认）按报告期末取不晚于该日的最近交易日；" +
                "ANN 按公告日取不早于该日的第一个交易日",
            example = "END"
        )
        @RequestParam("indicatorDateType", required = false) indicatorDateType: String?
    ): StockChartData = stockChartService.chart(tsCode, startDate, endDate, metrics, indicatorDateType)
}
