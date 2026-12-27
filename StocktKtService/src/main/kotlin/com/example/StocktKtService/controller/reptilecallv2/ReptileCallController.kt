package com.example.StocktKtService.controller.reptilecallv2

import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.service.reptilecallv2.BalanceSheetSyncService
import com.example.StocktKtService.service.reptilecallv2.CashflowStatementSyncService
import com.example.StocktKtService.service.reptilecallv2.IncomeStatementSyncService
import com.example.StocktKtService.service.reptilecallv2.IndustrySyncService
import com.example.StocktKtService.service.reptilecallv2.ShareOutBonusSyncService
import com.example.StocktKtService.service.reptilecallv2.ShareholderTotalSyncService
import com.example.StocktKtService.service.reptilecallv2.StockCodeNameSyncService
import com.example.StocktKtService.service.reptilecallv2.StockIndicatorSyncService
import com.example.StocktKtService.service.reptilecallv2.StockPriceSyncService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 爬虫服务调用入口 **v2**：同步股票基础信息、关键指标（单期 / 单股）、
 * 每日指标、历史股东户数、分红送股、三张财务报表（利润表 / 资产负债表 / 现金流量表）。
 *
 * 为什么单开一个包而不是在 v1 的 controller 里加个 /v2/xxx 的路径：
 * v2 的字段口径与 v1 不兼容（tushare 原生字段 vs 同花顺汇总后的 code/type/bourse），
 * 分包能让「哪些接口走新口径」一眼看清；等 v2 完整替代 v1 时，删掉整个 reptilecallv2 目录即可，
 * 不会留下一堆需要逐个判断归属的混编路由。
 *
 * 路径前缀 /api/v2/reptile 与 Python 服务的 /api/v2 呼应，但两者是独立的 API：
 * 本服务的 v2 仍是对外业务接口（拉取 + 落库），不是对 Python v2 的透传。
 *
 * 类名与 v1 的 ReptileCallController 相同、包不同，Spring 默认 bean 名会撞车，
 * 所以显式命名 reptileCallControllerV2。
 */
@Tag(name = "爬虫服务调用-v2", description = "v2 口径（tushare 数据源）的同步接口，字段原封不动落库")
@RestController("reptileCallControllerV2")
@RequestMapping("/api/v2/reptile")
class ReptileCallController(
    private val stockCodeNameSyncService: StockCodeNameSyncService,
    private val stockIndicatorSyncService: StockIndicatorSyncService,
    private val stockPriceSyncService: StockPriceSyncService,
    private val shareholderTotalSyncService: ShareholderTotalSyncService,
    private val shareOutBonusSyncService: ShareOutBonusSyncService,
    private val incomeStatementSyncService: IncomeStatementSyncService,
    private val balanceSheetSyncService: BalanceSheetSyncService,
    private val cashflowStatementSyncService: CashflowStatementSyncService,
    private val industrySyncService: IndustrySyncService
) {

    /**
     * 全量同步股票基础信息到 stock_code_name_v2。
     *
     * 入参与 Python 侧 `GET /api/v2/stocks/get-stock-list` 一致：**无入参**
     * （Python 侧默认查 list_status='L'，即在市股票），所以这里也不开放过滤条件，
     * 避免两边口径不一致。
     *
     * 出参与 v1 的同步接口保持同一套 SyncResult：total / saved / skipped / batches / costMs，
     * 调用方不需要为 v2 记第二种结构。
     */
    @Operation(
        summary = "全量同步股票基础信息（v2）",
        // 显式指定 operationId：v1 也有一个同名方法 syncStockList，
        // springdoc 默认按方法名生成，两个会重复，谁被改名成 xxx_1 取决于扫描顺序。
        // 生成客户端或做接口自动化时，名字必须稳定，所以这里写死。
        operationId = "syncStockListV2",
        description = "调用 Python 服务 /api/v2/stocks/get-stock-list（tushare stock_basic）拉取全量名单，" +
            "按 ts_code 幂等写入 stock_code_name_v2，返回同步统计。" +
            "接口返回的 17 个字段全部原样落库（含 YYYYMMDD 格式的上市/退市日期），" +
            "仅跳过 ts_code / symbol / name 为空的脏记录（三列是唯一键或 NOT NULL，缺了无法入库）"
    )
    @PostMapping("/sync-stock-list")
    fun syncStockList(): SyncResult = stockCodeNameSyncService.syncStockList()

    /**
     * 同步某个期限的全市场财务关键指标（v2）到 stock_financial_indicator_v2。
     *
     * 入参与 Python 侧 `GET /api/v2/stocks/stock-data-single` 对齐：**没有股票代码入参**，
     * period / startDate / endDate / annDate 至少传一个（都是 YYYYMMDD），推荐只传 period。
     * 刻意不开放 fields 参数：落库是整行 upsert，上游少给的列会覆盖掉库里已有的值。
     *
     * 一次调用会写入数千只股票的数据（一个报告期约 7000 行），耗时远高于按股票同步。
     *
     * 出参与 v1 的同步接口同一套 SyncResult：total 是上游返回的原始行数，
     * saved 是可入库行数，skipped 是 ts_code / end_date 缺失或重复被丢掉的记录数。
     */
    @Operation(
        summary = "同步关键指标（v2，按期限拉全市场）",
        operationId = "syncStockIndicatorV2",
        description = "调用 Python 服务 /api/v2/stocks/stock-data-single（tushare fina_indicator_vip）" +
            "拉取指定期限的全市场关键指标宽表，按 (ts_code, end_date) 幂等写入 stock_financial_indicator_v2。" +
            "接口返回的指标字段原样落库；skipped 包含两类：ts_code / end_date 缺失的脏记录，" +
            "以及同一 (股票, 报告期) 的重复记录（上游会给 update_flag=1/0 两条，优先保留更新版）。" +
            "period / startDate / endDate / annDate 至少传一个，格式 YYYYMMDD；" +
            "跨多期会触发上游 12000 行截断，建议一次一个 period"
    )
    @PostMapping("/sync-stock-indicator")
    fun syncStockIndicator(
        @Parameter(description = "指定报告期，格式 YYYYMMDD；如 20250930 表示三季报（推荐，一次一期）", example = "20250930")
        @RequestParam("period", required = false) period: String?,

        @Parameter(
            description = "股票代码，如 600519.SH。传了就只同步这一只（可不带任何期限条件）；" +
                "不传则按期限拉全市场",
            example = "600519.SH"
        )
        @RequestParam("tsCode", required = false) tsCode: String?,

        @Parameter(description = "报告期起，格式 YYYYMMDD", example = "20250101")
        @RequestParam("startDate", required = false) startDate: String?,

        @Parameter(description = "报告期止，格式 YYYYMMDD", example = "20251231")
        @RequestParam("endDate", required = false) endDate: String?,

        @Parameter(description = "公告日期，格式 YYYYMMDD", example = "20251030")
        @RequestParam("annDate", required = false) annDate: String?
    ): SyncResult = stockIndicatorSyncService.syncStockIndicator(
        period = period,
        startDate = startDate,
        endDate = endDate,
        annDate = annDate,
        tsCode = tsCode
    )

    /**
     * 单只股票的关键指标定点更新（同步返回）。
     *
     * 单股就是一次上游请求（实测 600519.SH 全历史 197 行 / 104 期、约 0.5 秒），同步返回结果最直观。
     *
     * 单股口径允许不带任何期限条件：上游对 `ts_code` 是「这一只的全历史」，
     * 实测 197 行远低于 12000 行上限，不存在截断风险。
     *
     * 落库与全市场走同一张表、同一段 upsert，指标字段集也相同（都是 tushare 默认列），
     * 所以单股重跑不会把全市场刷出来的值改坏。
     */
    @Operation(
        summary = "单只股票的关键指标定点更新（v2，同步）",
        operationId = "syncStockIndicatorByStockV2",
        description = "传 tsCode 只同步这一只股票（可再叠加 period 只同步某一期）。" +
            "不传 period 时拉该股全历史（实测 600519.SH 197 行 / 104 期，约 0.5 秒）。" +
            "崩溃/改数据后定点修复用。与其它关键指标同步互斥，撞上时返回 409"
    )
    @PostMapping("/sync-stock-indicator/stock")
    fun syncStockIndicatorByStock(
        @Parameter(description = "股票代码，如 600519.SH（后缀必须大写）", example = "600519.SH")
        @RequestParam("tsCode") tsCode: String,

        @Parameter(
            description = "可选，只同步该股的这一期；不传则拉全历史",
            example = "20260930"
        )
        @RequestParam("period", required = false) period: String?
    ): SyncResult = stockIndicatorSyncService.syncStockIndicator(period = period, tsCode = tsCode)

    /**
     * 同步每日指标（v2）到 stock_price_daily_v2。
     *
     * 入参与 Python 侧 `GET /api/v2/stocks/get-stock-price` 对齐（日期都是 YYYYMMDD）：
     * tsCode / tradeDate / startDate / endDate 全部可选，组合决定口径 ——
     * 全不传是「最近一个交易日的全市场」（实测 5580 行），这在 tushare 的 daily_basic 接口里是合法的默认行为。
     *
     * **口径变化**：这里同步的是 tushare **daily_basic（每日指标）**，
     * 只有收盘价 + 换手/量比 + PE/PB/PS/股息率 + 股本/市值，
     * **不包含开高低收、成交量额**（要 K 线请另接 daily）。
     * 股本/市值的单位是万股 / 万元，入库保持原值不做换算。
     *
     * 一个容易踩的坑：只传 tsCode 不传日期时，上游只返回**最近 1 个交易日**，
     * 不是全历史；补历史必须同时给 startDate / endDate。
     *
     * 与 v1 的 /api/v1/reptile/sync-stock-price 的区别：
     * v1 按 6 位 code 拉、带 sh/ 前缀、支持 qfq/hfq 三套复权的腾讯日线；
     * v2 按 ts_code 拉、只给当日指标，表也是独立的 stock_price_daily_v2。
     *
     * 出参与其它同步接口同一套 SyncResult。
     */
    @Operation(
        summary = "同步每日指标（v2）",
        operationId = "syncStockPriceV2",
        description = "调用 Python 服务 /api/v2/stocks/get-stock-price（tushare daily_basic），" +
            "按 (ts_code, trade_date) 幂等写入 stock_price_daily_v2，返回同步统计。" +
            "内容是收盘价 + 换手率/量比 + PE/PB/PS/股息率 + 股本/市值，" +
            "**不含开高低收与成交量额**（那是 tushare daily 的口径，不在本表）。" +
            "tsCode 不传则按交易日拉全市场；只传 tsCode 时上游只给最近 1 个交易日，" +
            "补历史需同时传 startDate / endDate。" +
            "tradeDate 传非交易日上游返回空列表（不报错，saved=0）。" +
            "股本单位是万股、市值单位是万元，入库保持上游原值不做换算。" +
            "skipped = 缺 ts_code / trade_date 的脏行 + 同一 (股票, 交易日) 的重复行。" +
            "上游单次上限 6000 行，跨 2 天以上的全市场区间就会截断（响应里的 truncated），建议按 tradeDate 单日同步"
    )
    @PostMapping("/sync-stock-price")
    fun syncStockPrice(
        @Parameter(description = "TS 代码，如 600519.SH；不传则按交易日拉全市场", example = "600519.SH")
        @RequestParam("tsCode", required = false) tsCode: String?,

        @Parameter(description = "交易日，格式 YYYYMMDD；非交易日返回空列表", example = "20261209")
        @RequestParam("tradeDate", required = false) tradeDate: String?,

        @Parameter(
            description = "开始日期，格式 YYYYMMDD；与 tsCode 搭配取单只股票的一段指标（只传 tsCode 时上游只给最近 1 天）",
            example = "20260101"
        )
        @RequestParam("startDate", required = false) startDate: String?,

        @Parameter(description = "结束日期，格式 YYYYMMDD", example = "20261209")
        @RequestParam("endDate", required = false) endDate: String?
    ): SyncResult = stockPriceSyncService.syncStockPrice(tsCode, tradeDate, startDate, endDate)

    /**
     * 同步历史股东户数（v2）到 stock_shareholder_total_v2。
     *
     * 入参与 Python 侧 `GET /api/v2/stocks/get-shareholder-total` 对齐。
     * **注意两个只差一个下划线的参数**（上游原样定义，这里不改名）：
     * - enddate：截止日期（报告期末，20260930）
     * - endDate：公告结束日期，与 startDate 组成公告日区间
     *
     * 全不传是「全市场最新一批」（约 5500 行）。上游单次上限就是 5500 行，
     * 全市场口径必然触顶，需要按公告日区间或报告期分批拉。
     *
     * 出参与其它同步接口同一套 SyncResult：total 是上游原始行数，
     * saved 是可入库行数，skipped 是缺 ts_code / end_date 或同键重复被丢掉的条数。
     */
    @Operation(
        summary = "同步历史股东户数（v2）",
        operationId = "syncShareholderTotalV2",
        description = "调用 Python 服务 /api/v2/stocks/get-shareholder-total（tushare stk_holdernumber），" +
            "按 (ts_code, end_date) 幂等写入 stock_shareholder_total_v2，返回同步统计。" +
            "tsCode 传单只股票（含全部历史），enddate 传某个报告期末拉全市场，" +
            "startDate + endDate 按**公告日**区间过滤（注意 enddate 与 endDate 含义不同）。" +
            "holder_num 上游偶发为空，落库保持 NULL（不写 0，避免把「未知」当成「零股东」）。" +
            "上游单次上限实测 5500 行，全市场口径容易触顶（响应里的 truncated）"
    )
    @PostMapping("/sync-shareholder-total")
    fun syncShareholderTotal(
        @Parameter(description = "TS 代码，如 600519.SH", example = "600519.SH")
        @RequestParam("tsCode", required = false) tsCode: String?,

        @Parameter(description = "公告日期（单日），格式 YYYYMMDD", example = "20261031")
        @RequestParam("annDate", required = false) annDate: String?,

        @Parameter(description = "截止日期（报告期末），注意区别于 endDate", example = "20260930")
        @RequestParam("enddate", required = false) enddate: String?,

        @Parameter(description = "公告开始日期，格式 YYYYMMDD", example = "20261101")
        @RequestParam("startDate", required = false) startDate: String?,

        @Parameter(description = "公告结束日期，注意区别于 enddate", example = "20261130")
        @RequestParam("endDate", required = false) endDate: String?
    ): SyncResult = shareholderTotalSyncService.syncShareholderTotal(
        tsCode, annDate, enddate, startDate, endDate
    )

    /**
     * 同步分红送股（v2）到 stock_share_out_bonus_v2。
     *
     * 入参与 Python 侧 `GET /api/v2/stocks/get-share-out-bonus` 对齐。
     * **定位条件至少给一个**（tsCode / annDate / recordDate / exDate / impAnnDate），
     * 全空时上游直接报参数校验失败，所以这里先挡成 400。
     * divProc 只是附加过滤（Python 侧在返回结果上本地筛），不能单独使用。
     *
     * 落库按 (ts_code, end_date, div_proc) 分行：同一分红年度的
     * 预披露 / 预案 / 股东大会通过 / 实施 各占一行，取最终方案请筛 div_proc='实施'。
     */
    @Operation(
        summary = "同步分红送股（v2）",
        operationId = "syncShareOutBonusV2",
        description = "调用 Python 服务 /api/v2/stocks/get-share-out-bonus（tushare dividend），" +
            "按 (ts_code, end_date, div_proc) 幂等写入 stock_share_out_bonus_v2，返回同步统计。" +
            "tsCode / annDate / recordDate / exDate / impAnnDate 至少传一个（日期格式 YYYYMMDD），" +
            "divProc（预披露/预案/股东大会通过/实施）只能作为附加过滤。" +
            "同一分红年度会保留多条进度记录，只有 div_proc='实施' 那条的 exDate / cashDiv 是最终值。" +
            "skipped 包含两类：缺 ts_code / end_date 的脏行，以及同一 (股票, 年度, 进度) 的重复行" +
            "（上游对同一公告日会给出数值微差的两条，这里保留第一条）"
    )
    @PostMapping("/sync-share-out-bonus")
    fun syncShareOutBonus(
        @Parameter(description = "TS 代码，如 600519.SH（推荐，单只股票全历史约 90 行）", example = "600519.SH")
        @RequestParam("tsCode", required = false) tsCode: String?,

        @Parameter(description = "公告日（预案、决案），格式 YYYYMMDD", example = "20260815")
        @RequestParam("annDate", required = false) annDate: String?,

        @Parameter(description = "股权登记日，格式 YYYYMMDD", example = "20260619")
        @RequestParam("recordDate", required = false) recordDate: String?,

        @Parameter(description = "除权除息日，格式 YYYYMMDD", example = "20260622")
        @RequestParam("exDate", required = false) exDate: String?,

        @Parameter(description = "实施公告日，格式 YYYYMMDD", example = "20260613")
        @RequestParam("impAnnDate", required = false) impAnnDate: String?,

        @Parameter(description = "实施进度过滤：预披露 / 预案 / 股东大会通过 / 实施（只能附加使用）", example = "实施")
        @RequestParam("divProc", required = false) divProc: String?
    ): SyncResult = shareOutBonusSyncService.syncShareOutBonus(
        tsCode, annDate, recordDate, exDate, impAnnDate, divProc
    )

    /**
     * 同步利润表（v2）到 stock_income_statement_v2。
     *
     * 入参与 Python 侧 `GET /api/v2/stocks/get-income-statement` 对齐（字段名不改，日期 YYYYMMDD）：
     * - tsCode 必填（上游只支持按单只股票查询）
     * - period / startDate / endDate 都是**报告期**口径（不是公告日），可组合使用
     * - startDate 不传（或空白）默认 20150101，与每日指标 / 关键指标的窗口默认口径一致
     * - reportType 1 合并报表（累计）/ 2 单季合并，不传按上游默认（1）
     *
     * 幂等键 (ts_code, end_date, report_type)：同一报告期同时存在 1 和 2 两种口径，互不覆盖。
     * 单股全历史一般几十到一百多行，远低于上游 10000 行上限，同步返回结果最直观。
     */
    @Operation(
        summary = "同步利润表（v2，单只股票）",
        operationId = "syncIncomeStatementV2",
        description = "调用 Python 服务 /api/v2/stocks/get-income-statement（tushare income_vip），" +
            "按 (ts_code, end_date, report_type) 幂等写入 stock_income_statement_v2，返回同步统计。" +
            "tsCode 必填（上游只支持单只股票）；period 指定单个报告期，" +
            "startDate / endDate 是**报告期**区间（与资产负债表 / 现金流量表的公告日区间口径不同）；" +
            "startDate 不传默认 20150101。reportType：1 合并报表（累计）/ 2 单季合并，不传按上游默认 1。" +
            "接口返回的科目原样落库（单位元，非本行业科目为 NULL）；" +
            "skipped 包含缺 ts_code / end_date 的脏行，以及同一 (股票, 报告期, 报表类型) 的重复行" +
            "（上游会给 update_flag=1/0 两条，优先保留更新版）"
    )
    @PostMapping("/sync-income-statement")
    fun syncIncomeStatement(
        @Parameter(description = "TS 代码，如 600519.SH（必填，后缀必须大写）", example = "600519.SH")
        @RequestParam("tsCode") tsCode: String,

        @Parameter(description = "指定单个报告期，格式 YYYYMMDD；如 20260930 表示三季报", example = "20260930")
        @RequestParam("period", required = false) period: String?,

        @Parameter(description = "报告期起，格式 YYYYMMDD；不传默认 20150101（注意：利润表按报告期筛，不是公告日）", example = "20150101")
        @RequestParam("startDate", required = false) startDate: String?,

        @Parameter(description = "报告期止，格式 YYYYMMDD（注意：利润表按报告期筛，不是公告日）", example = "20260930")
        @RequestParam("endDate", required = false) endDate: String?,

        @Parameter(description = "报表类型：1 合并报表（累计）/ 2 单季合并；不传按上游默认 1", example = "1")
        @RequestParam("reportType", required = false) reportType: String?
    ): SyncResult = incomeStatementSyncService.syncIncomeStatement(
        tsCode, period, startDate.orDefaultStartDate(), endDate, reportType
    )

    /**
     * 同步资产负债表（v2）到 stock_balance_sheet_v2。
     *
     * 入参与 Python 侧 `GET /api/v2/stocks/get-balance-sheet` 对齐（字段名不改，日期 YYYYMMDD）：
     * - tsCode 必填
     * - period 是单个报告期；startDate / endDate 是**公告日**区间（与利润表不同）
     * - startDate 不传（或空白）默认 20150101
     * - reportType 1 合并报表 / 2 单季合并，不传按上游默认（1）
     */
    @Operation(
        summary = "同步资产负债表（v2，单只股票）",
        operationId = "syncBalanceSheetV2",
        description = "调用 Python 服务 /api/v2/stocks/get-balance-sheet（tushare balancesheet_vip），" +
            "按 (ts_code, end_date, report_type) 幂等写入 stock_balance_sheet_v2，返回同步统计。" +
            "tsCode 必填（上游只支持单只股票）；period 指定单个报告期，" +
            "startDate / endDate 是**公告日**区间（注意与利润表的报告期区间口径不同）；" +
            "startDate 不传默认 20150101。" +
            "reportType：1 合并报表 / 2 单季合并，不传按上游默认 1。" +
            "接口返回的科目原样落库（单位元，非本行业科目为 NULL）；" +
            "skipped 包含缺 ts_code / end_date 的脏行，以及同一 (股票, 报告期, 报表类型) 的重复行" +
            "（优先保留 update_flag=1 的更新版）"
    )
    @PostMapping("/sync-balance-sheet")
    fun syncBalanceSheet(
        @Parameter(description = "TS 代码，如 600519.SH（必填，后缀必须大写）", example = "600519.SH")
        @RequestParam("tsCode") tsCode: String,

        @Parameter(description = "指定单个报告期，格式 YYYYMMDD；如 20260930 表示三季报", example = "20260930")
        @RequestParam("period", required = false) period: String?,

        @Parameter(description = "公告开始日期，格式 YYYYMMDD；不传默认 20150101（资产负债表按公告日筛）", example = "20150101")
        @RequestParam("startDate", required = false) startDate: String?,

        @Parameter(description = "公告结束日期，格式 YYYYMMDD（资产负债表按公告日筛）", example = "20261231")
        @RequestParam("endDate", required = false) endDate: String?,

        @Parameter(description = "报表类型：1 合并报表 / 2 单季合并；不传按上游默认 1", example = "1")
        @RequestParam("reportType", required = false) reportType: String?
    ): SyncResult = balanceSheetSyncService.syncBalanceSheet(
        tsCode, period, startDate.orDefaultStartDate(), endDate, reportType
    )

    /**
     * 同步现金流量表（v2）到 stock_cashflow_statement_v2。
     *
     * 入参与 Python 侧 `GET /api/v2/stocks/get-cashflow-statement` 对齐（字段名不改，日期 YYYYMMDD）：
     * - tsCode 必填
     * - period 是单个报告期；startDate / endDate 是**公告日**区间（与利润表不同）
     * - startDate 不传（或空白）默认 20150101
     * - reportType 1 合并报表 / 2 单季合并，不传按上游默认（1）
     */
    @Operation(
        summary = "同步现金流量表（v2，单只股票）",
        operationId = "syncCashflowStatementV2",
        description = "调用 Python 服务 /api/v2/stocks/get-cashflow-statement（tushare cashflow_vip），" +
            "按 (ts_code, end_date, report_type) 幂等写入 stock_cashflow_statement_v2，返回同步统计。" +
            "tsCode 必填（上游只支持单只股票）；period 指定单个报告期，" +
            "startDate / endDate 是**公告日**区间（注意与利润表的报告期区间口径不同）；" +
            "startDate 不传默认 20150101。" +
            "reportType：1 合并报表（累计）/ 2 单季合并，不传按上游默认 1。" +
            "接口返回的科目原样落库（单位元，非本行业科目为 NULL）；" +
            "skipped 包含缺 ts_code / end_date 的脏行，以及同一 (股票, 报告期, 报表类型) 的重复行" +
            "（优先保留 update_flag=1 的更新版）"
    )
    @PostMapping("/sync-cashflow-statement")
    fun syncCashflowStatement(
        @Parameter(description = "TS 代码，如 600519.SH（必填，后缀必须大写）", example = "600519.SH")
        @RequestParam("tsCode") tsCode: String,

        @Parameter(description = "指定单个报告期，格式 YYYYMMDD；如 20260930 表示三季报", example = "20260930")
        @RequestParam("period", required = false) period: String?,

        @Parameter(description = "公告开始日期，格式 YYYYMMDD；不传默认 20150101（现金流量表按公告日筛）", example = "20150101")
        @RequestParam("startDate", required = false) startDate: String?,

        @Parameter(description = "公告结束日期，格式 YYYYMMDD（现金流量表按公告日筛）", example = "20261231")
        @RequestParam("endDate", required = false) endDate: String?,

        @Parameter(description = "报表类型：1 合并报表 / 2 单季合并；不传按上游默认 1", example = "1")
        @RequestParam("reportType", required = false) reportType: String?
    ): SyncResult = cashflowStatementSyncService.syncCashflowStatement(
        tsCode, period, startDate.orDefaultStartDate(), endDate, reportType
    )

    /**
     * 全量同步申万行业分类（v2）到 stock_industry_classify_v2。
     *
     * 入参与 Python 侧 `GET /api/v2/stocks/get-industry-classify` 对齐：无必填入参，本接口不开放过滤，
     * 固定一次拉整棵分类树（L1/L2/L3 约 300~400 个节点）。
     * 写入是同一事务内整表替换（DELETE + 批量 INSERT），重复调用不会堆重复行；
     * 上游 truncated=true 时直接报错且不动原表。
     */
    @Operation(
        summary = "全量同步申万行业分类（v2）",
        operationId = "syncIndustryClassifyV2",
        description = "调用 Python 服务 /api/v2/stocks/get-industry-classify（tushare index_classify）" +
            "拉取全量申万行业分类树（一级 / 二级 / 三级节点），整表替换写入 stock_industry_classify_v2，返回同步统计。" +
            "接口返回字段原样落库（index_code / industry_name / level / industry_code / is_pub / parent_code）；" +
            "skipped 为缺 index_code / industry_name / level 的脏记录与同批重复 index_code。" +
            "整表替换：本次快照外的旧节点会被清掉；上游返回空列表或 truncated=true 时不改表"
    )
    @PostMapping("/sync-industry-classify")
    fun syncIndustryClassify(): SyncResult = industrySyncService.syncIndustryClassify()

    /**
     * 全量同步申万行业成分股（v2，当前最新归属）到 stock_industry_member_v2。
     *
     * 固定传 is_new=Y：只拉当前最新归属（约 5500 行，低于上游单次上限 10000，一次拉完，不需要水位）。
     * 写入是同一事务内整表替换（DELETE + 批量 INSERT）：旧归属（股票调出/换行业）会被清掉；
     * 上游 truncated=true 时直接报错且不动原表。
     */
    @Operation(
        summary = "全量同步申万行业成分股（v2）",
        operationId = "syncIndustryMemberV2",
        description = "调用 Python 服务 /api/v2/stocks/get-industry-member（tushare index_member_all，固定 is_new=Y）" +
            "拉取当前最新申万行业归属（约 5500 只股票，一行 = 一只股票的一/二/三级行业归属），" +
            "整表替换写入 stock_industry_member_v2，返回同步统计。" +
            "接口返回字段原样落库（l1/l2/l3 的 code 与 name、ts_code、name、in_date、out_date、is_new）；" +
            "skipped 为缺 ts_code 的脏记录与 (ts_code, l3_code, in_date) 重复行。" +
            "只同步当前成分（is_new=Y）：全量历史归属可能超过上游单次 10000 行上限，不在此接口范围；" +
            "上游返回空列表或 truncated=true 时不改表"
    )
    @PostMapping("/sync-industry-member")
    fun syncIndustryMember(): SyncResult = industrySyncService.syncIndustryMember()

    /** 三大报表单次同步的 startDate 默认值：不传或空白按 2015-01-01 起（与每日指标 / 关键指标窗口默认口径一致） */
    private fun String?.orDefaultStartDate(): String =
        this?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_START_DATE

    private companion object {
        const val DEFAULT_START_DATE = "20150101"
    }
}
