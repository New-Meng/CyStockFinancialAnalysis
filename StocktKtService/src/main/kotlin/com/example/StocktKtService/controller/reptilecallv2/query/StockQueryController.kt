package com.example.StocktKtService.controller.reptilecallv2.query

import com.example.StocktKtService.common.model.PageResult
import com.example.StocktKtService.model.reptilecallv2.query.StockBasicItem
import com.example.StocktKtService.model.reptilecallv2.query.StockChartData
import com.example.StocktKtService.model.reptilecallv2.query.StockStatementsData
import com.example.StocktKtService.service.reptilecallv2.query.StockChartService
import com.example.StocktKtService.service.reptilecallv2.query.StockQueryService
import com.example.StocktKtService.service.reptilecallv2.query.StockStatementQueryService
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
@Tag(name = "股票查询-v2", description = "v2 股票只读查询：股票基础信息分页（stock_code_name_v2）、单只股票图表聚合数据、单只股票财务三大报表历史，与同步任务接口、同步调用接口分组独立")
@RestController("stockQueryControllerV2")
@RequestMapping("/api/v2/reptile/stock")
class StockQueryController(
    private val stockQueryService: StockQueryService,
    private val stockChartService: StockChartService,
    private val stockStatementQueryService: StockStatementQueryService
) {

    @Operation(
        summary = "分页查询股票列表（v2）",
        operationId = "listStockBasicV2",
        description = "按条件分页查询 stock_code_name_v2，按 ts_code 升序返回。" +
            "symbol 按不带后缀的股票代码精确匹配（入参带 '.' 时改按 ts_code 精确匹配，兼容 600519.SH）；" +
            "name / area / industry / actEntType 为包含匹配（LIKE '%值%'，传空串视为不过滤）；" +
            "行业分类过滤：industryType 为编制行业类型（SW=申万，CSI=中证），" +
            "只有传了 industryType 才生效——不传时 industryLevel / industryCode 一律忽略（传了也不管）；" +
            "传了 industryType 后可叠加 industryLevel（L1/L2/L3）与 industryCode（申万 index_code 如 850111.SI，" +
            "也兼容 industry_code 如 110101，服务端会先换成 index_code）；" +
            "只传 industryType 表示筛出在该编制体系下有行业归属的股票；" +
            "目前仅接入 SW（申万，数据在 stock_industry_member_v2），中证（CSI）尚未接入会返回 400；" +
            "列表每条额外带出该股当前申万一/二/三级行业：swL1Code/swL1Name、swL2Code/swL2Name、swL3Code/swL3Name（LEFT JOIN 成分股表，无归属时不返回该字段）；" +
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

        @Parameter(
            description = "编制行业类型：SW 申万 / CSI 中证（大小写不敏感）；不传则不按行业分类过滤，" +
                "此时 industryLevel / industryCode 传了也不管（忽略）。当前仅 SW 已接入数据，CSI 返回 400",
            example = "SW"
        )
        @RequestParam("industryType", required = false) industryType: String?,

        @Parameter(
            description = "行业分类等级：L1 一级 / L2 二级 / L3 三级；仅在传了 industryType 时生效（不传类型时忽略）；" +
                "传了等级不传代码表示该等级有归属的股票；传其它值返回 400",
            example = "L3"
        )
        @RequestParam("industryLevel", required = false) industryLevel: String?,

        @Parameter(
            description = "行业分类代码：申万行业指数代码 indexCode（如 850111.SI，推荐），" +
                "也兼容行业代码 industryCode（如 110101，服务端会按等级反查成 indexCode）；" +
                "仅在传了 industryType 时生效（不传类型时忽略）；不传等级时匹配任一等级",
            example = "850111.SI"
        )
        @RequestParam("industryCode", required = false) industryCode: String?,

        @Parameter(description = "页码，从 1 开始，默认 1", example = "1")
        @RequestParam("page", required = false) page: Int?,

        @Parameter(description = "每页条数，默认 20，范围 1~100", example = "20")
        @RequestParam("size", required = false) size: Int?
    ): PageResult<StockBasicItem> = stockQueryService.list(
        symbol, name, area, industry, actEntType,
        industryType, industryLevel, industryCode,
        page, size
    )

    @Operation(
        summary = "查询单只股票图表聚合数据（v2）",
        operationId = "getStockChartV2",
        description = "按股票代码一次返回四块数据，前端用 priceSeries 作基准 X 轴直接喂 ECharts：" +
            "priceSeries（stock_price_daily_v2 全部每日指标字段：收盘价、换手率、自由流通换手率、量比、PE/PB/PS、股息率、股本、市值等，不复权）、" +
            "dividends（stock_share_out_bonus_v2 仅 div_proc='实施'，按除权除息日筛区间）、" +
            "shareholders（stock_shareholder_total_v2 股东户数，按报告期末筛区间）、" +
            "indicators（stock_financial_indicator_v2 关键指标，只返回 metrics 指定的列）。" +
            "每个非价格点都带原始日期（分红为 rawDate；股东户数/指标为 endDate + annDate）与对齐后日期 alignDate：" +
            "alignDate 是已对齐到基准交易日序列的日期" +
            "（END=不晚于原始日期的最近交易日；ANN=不早于公告日的第一个交易日，ann_date 缺失回退报告期末；" +
            "分红固定按除权除息日向下取整），前端直接按 alignDate 关联 tradeDate 即可，无需自己处理非交易日。" +
            "日期支持 yyyy-MM-dd / yyyyMMdd；startDate 不传默认 endDate 往前 3 年，endDate 不传默认今天；" +
            "metrics 为逗号分隔的指标列名（snake_case 白名单，最多 20 个，不传取默认 eps,roe,netprofit_yoy,debt_to_assets）；" +
            "白名单除 stock_financial_indicator_v2 的指标列外，还支持按 (ts_code, end_date) 关联利润表/现金流量表（report_type='1'）的字段：" +
            "n_income_attr_p（归母净利润）、total_revenue（营业总收入）、n_cashflow_act（经营活动现金流净额）、n_income（净利润）、" +
            "ocf_to_n_income（净现比 = 经营活动现金流净额 / 净利润）；" +
            "holder_num（股东人数）按 (ts_code, end_date) 取自股东人数表 stock_shareholder_total_v2。" +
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
                "另支持报表关联字段 n_income_attr_p / total_revenue / n_cashflow_act / n_income / ocf_to_n_income " +
                "与股东人数 holder_num；" +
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

    @Operation(
        summary = "查询单只股票财务三大报表历史数据（v2）",
        operationId = "getStockStatementsV2",
        description = "按股票代码一次返回三张报表的历史数据：incomeStatements（利润表 stock_income_statement_v2）、" +
            "balanceSheets（资产负债表 stock_balance_sheet_v2）、cashflowStatements（现金流量表 stock_cashflow_statement_v2）。" +
            "三张表统一按**报告期末 end_date** 筛区间（不是公告日），每个列表按 end_date、report_type 升序。" +
            "日期支持 yyyy-MM-dd / yyyyMMdd；startDate 不传默认 2015-01-01，endDate 不传默认今天；startDate 晚于 endDate 返回 400。" +
            "股票代码支持不带后缀或带后缀（600519 / 600519.SH，大小写不敏感），同时返回 basic 基础信息。" +
            "行数据为整行键值对：key 是 tushare 原生 snake_case 字段名，日期列（ann_date / f_ann_date / end_date）为 yyyy-MM-dd 字符串，" +
            "数值列保持数字，已剔除 id / created_at / updated_at。" +
            "同一报告期可能有 report_type=1（合并报表）与 report_type=2（单季合并）两行，由调用方按需取用。"
    )
    @GetMapping("/statements")
    fun statements(
        @Parameter(description = "股票代码，支持不带后缀或带后缀（600519 / 600519.SH，大小写不敏感）", example = "600519.SH")
        @RequestParam("tsCode", required = false) tsCode: String?,

        @Parameter(description = "起始日期（按报告期末 end_date 筛）：yyyy-MM-dd 或 yyyyMMdd；不传默认 2015-01-01", example = "2015-01-01")
        @RequestParam("startDate", required = false) startDate: String?,

        @Parameter(description = "结束日期（按报告期末 end_date 筛）：yyyy-MM-dd 或 yyyyMMdd；不传默认今天", example = "2026-12-26")
        @RequestParam("endDate", required = false) endDate: String?
    ): StockStatementsData = stockStatementQueryService.statements(tsCode, startDate, endDate)
}
