package com.example.StocktKtService.model.reptilecallv2

import com.example.StocktKtService.model.reptilecall.AkshareResponse
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import java.math.BigDecimal

/**
 * 三方 Python 服务的 **v2** 报文模型（与 reptilecallv2/AkshareClient 一一对应）。
 *
 * 与 v1 的差异只有数据源和字段集合：v2 走 tushare `stock_basic`，返回的是 tushare 原生英文列名，
 * 不需要像 v1 那样再做「中文列名 → 英文名」的映射。
 *
 * 复用 v1 的 [AkshareResponse] 外壳接口：v2 与 v1 是同一台服务，
 * `{code,msg,data}` 的外壳和成功码 0 完全一致，没必要再定义一份同形状的接口。
 *
 * 三个刻意的声明方式：
 * 1. **全部字段可空**（String?）：tushare 文档标注 area / industry / fullname 等「可能为空」，
 *    声明成非空会让一条缺字段的记录把整个响应体判成反序列化失败；
 * 2. **日期保持 String**：tushare 给的是 "YYYYMMDD"（如 20010827），不是 ISO 日期。
 *    在这里转 LocalDate 只会引入一次「格式不符就整包失败」的风险，落库同样是原样的 VARCHAR(8)；
 * 3. **不在这里做任何整形**（trim / 大小写 / 空串转 null 全部不做）：需求是「原封不动入库」，
 *    模型只负责如实接收，判断逻辑留在 service 层。
 *
 * 这组类是内部模型，只用于反序列化，不对外暴露；接口出参仍是 SyncResult。
 */

/**
 * 实测真实结构（tushare 口径）：
 * {"code":0,"msg":"获取股票列表成功","data":{"items":[{...17 个字段...}],"total":5400}}
 *
 * 注意 code 的成功值仍是 0（与 v1 一致），不是 HTTP 200 —— 复用了同一个 AkshareResponse 约定。
 */
data class AkshareStockListResponse(
    @JsonProperty("code") override val code: Int? = null,
    @JsonProperty("msg") override val msg: String? = null,
    @JsonProperty("data") val data: AkshareStockListData? = null
) : AkshareResponse

/** data 层级：items 是股票数组，total 是总条数 */
data class AkshareStockListData(
    @JsonProperty("items") val items: List<AkshareStockItem>? = null,
    @JsonProperty("total") val total: Int? = null
)

/**
 * tushare stock_basic 单条记录，字段名与 Python 侧 StockBasicItem 完全一致。
 *
 * 字段含义见 建表sql/stock.sql 里 stock_code_name_v2 的列注释，这里不重复；
 * 唯一需要留意的是 list_status：Python 侧默认只查 "L"（在市），所以正常数据里它恒为 L，
 * 但模型不假设这一点，照实接收。
 */
data class AkshareStockItem(
    @JsonProperty("ts_code") val tsCode: String? = null,
    @JsonProperty("symbol") val symbol: String? = null,
    @JsonProperty("name") val name: String? = null,
    @JsonProperty("area") val area: String? = null,
    @JsonProperty("industry") val industry: String? = null,
    @JsonProperty("fullname") val fullname: String? = null,
    @JsonProperty("enname") val enname: String? = null,
    @JsonProperty("cnspell") val cnspell: String? = null,
    @JsonProperty("market") val market: String? = null,
    @JsonProperty("exchange") val exchange: String? = null,
    @JsonProperty("curr_type") val currType: String? = null,
    @JsonProperty("list_status") val listStatus: String? = null,
    @JsonProperty("list_date") val listDate: String? = null,
    @JsonProperty("delist_date") val delistDate: String? = null,
    @JsonProperty("is_hs") val isHs: String? = null,
    @JsonProperty("act_name") val actName: String? = null,
    @JsonProperty("act_ent_type") val actEntType: String? = null
)

// ============================ 关键指标 stock-data-single（v2 / tushare） ============================

/**
 * {"items":[{"ts_code":"600519.SH","end_date":"20250930",...}],"total":7175,"truncated":false}
 *
 * 与 v1 的关键差别：v2 走 tushare fina_indicator，**一行 = 一只股票的一个报告期**（宽表），
 * 且接口是「一个期限 × 全市场」，一次返回数千只股票；不是 v1 那种「一行 = 报告期 × 指标」的长表，
 * 所以这里没有 metric_name / value / single，而是 163 个以 tushare 原生列名命名的字段。
 *
 * 三个声明要点：
 * 1. 全部字段可空：tushare 对非必显字段（文档标 N）经常返回 null；
 * 2. 数值用 BigDecimal? 而不是 Double?：接口是 JSON number，Double 会引入二进制误差，
 *    与列类型 DECIMAL(28,6) 也不一致；
 * 3. ts_code / ann_date / end_date / update_flag 保持 String?：前三个是 tushare 的 "YYYYMMDD"
 *    文本，转换交给 service，模型只如实接收。
 *
 * @JsonIgnoreProperties(ignoreUnknown = true)：Python 侧 StockIndicatorItem 开了 extra="allow"，
 * tushare 以后新增字段会原样透传，模型不认识的列必须忽略而不是整包反序列化失败。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AkshareStockIndicatorItem(
    @JsonProperty("ts_code") val tsCode: String? = null,
    @JsonProperty("ann_date") val annDate: String? = null,
    @JsonProperty("end_date") val endDate: String? = null,
    @JsonProperty("eps") val eps: BigDecimal? = null,
    @JsonProperty("dt_eps") val dtEps: BigDecimal? = null,
    @JsonProperty("total_revenue_ps") val totalRevenuePs: BigDecimal? = null,
    @JsonProperty("revenue_ps") val revenuePs: BigDecimal? = null,
    @JsonProperty("capital_rese_ps") val capitalResePs: BigDecimal? = null,
    @JsonProperty("surplus_rese_ps") val surplusResePs: BigDecimal? = null,
    @JsonProperty("undist_profit_ps") val undistProfitPs: BigDecimal? = null,
    @JsonProperty("bps") val bps: BigDecimal? = null,
    @JsonProperty("ocfps") val ocfps: BigDecimal? = null,
    @JsonProperty("retainedps") val retainedps: BigDecimal? = null,
    @JsonProperty("cfps") val cfps: BigDecimal? = null,
    @JsonProperty("ebit_ps") val ebitPs: BigDecimal? = null,
    @JsonProperty("fcff_ps") val fcffPs: BigDecimal? = null,
    @JsonProperty("fcfe_ps") val fcfePs: BigDecimal? = null,
    @JsonProperty("diluted2_eps") val diluted2Eps: BigDecimal? = null,
    @JsonProperty("extra_item") val extraItem: BigDecimal? = null,
    @JsonProperty("profit_dedt") val profitDedt: BigDecimal? = null,
    @JsonProperty("gross_margin") val grossMargin: BigDecimal? = null,
    @JsonProperty("current_ratio") val currentRatio: BigDecimal? = null,
    @JsonProperty("quick_ratio") val quickRatio: BigDecimal? = null,
    @JsonProperty("cash_ratio") val cashRatio: BigDecimal? = null,
    @JsonProperty("netdebt") val netdebt: BigDecimal? = null,
    @JsonProperty("interestdebt") val interestdebt: BigDecimal? = null,
    @JsonProperty("current_exint") val currentExint: BigDecimal? = null,
    @JsonProperty("noncurrent_exint") val noncurrentExint: BigDecimal? = null,
    @JsonProperty("tangible_asset") val tangibleAsset: BigDecimal? = null,
    @JsonProperty("working_capital") val workingCapital: BigDecimal? = null,
    @JsonProperty("networking_capital") val networkingCapital: BigDecimal? = null,
    @JsonProperty("invest_capital") val investCapital: BigDecimal? = null,
    @JsonProperty("retained_earnings") val retainedEarnings: BigDecimal? = null,
    @JsonProperty("debt_to_assets") val debtToAssets: BigDecimal? = null,
    @JsonProperty("assets_to_eqt") val assetsToEqt: BigDecimal? = null,
    @JsonProperty("dp_assets_to_eqt") val dpAssetsToEqt: BigDecimal? = null,
    @JsonProperty("currentdebt_to_debt") val currentdebtToDebt: BigDecimal? = null,
    @JsonProperty("longdeb_to_debt") val longdebToDebt: BigDecimal? = null,
    @JsonProperty("debt_to_eqt") val debtToEqt: BigDecimal? = null,
    @JsonProperty("eqt_to_debt") val eqtToDebt: BigDecimal? = null,
    @JsonProperty("eqt_to_interestdebt") val eqtToInterestdebt: BigDecimal? = null,
    @JsonProperty("eqt_to_talcapital") val eqtToTalcapital: BigDecimal? = null,
    @JsonProperty("int_to_talcap") val intToTalcap: BigDecimal? = null,
    @JsonProperty("tangibleasset_to_debt") val tangibleassetToDebt: BigDecimal? = null,
    @JsonProperty("tangasset_to_intdebt") val tangassetToIntdebt: BigDecimal? = null,
    @JsonProperty("tangibleasset_to_netdebt") val tangibleassetToNetdebt: BigDecimal? = null,
    @JsonProperty("tbassets_to_totalassets") val tbassetsToTotalassets: BigDecimal? = null,
    @JsonProperty("ocf_to_debt") val ocfToDebt: BigDecimal? = null,
    @JsonProperty("ocf_to_shortdebt") val ocfToShortdebt: BigDecimal? = null,
    @JsonProperty("ocf_to_interestdebt") val ocfToInterestdebt: BigDecimal? = null,
    @JsonProperty("ocf_to_netdebt") val ocfToNetdebt: BigDecimal? = null,
    @JsonProperty("ebit_to_interest") val ebitToInterest: BigDecimal? = null,
    @JsonProperty("longdebt_to_workingcapital") val longdebtToWorkingcapital: BigDecimal? = null,
    @JsonProperty("ebitda_to_debt") val ebitdaToDebt: BigDecimal? = null,
    @JsonProperty("cash_to_liqdebt") val cashToLiqdebt: BigDecimal? = null,
    @JsonProperty("cash_to_liqdebt_withinterest") val cashToLiqdebtWithinterest: BigDecimal? = null,
    @JsonProperty("op_to_liqdebt") val opToLiqdebt: BigDecimal? = null,
    @JsonProperty("op_to_debt") val opToDebt: BigDecimal? = null,
    @JsonProperty("inv_turn") val invTurn: BigDecimal? = null,
    @JsonProperty("invturn_days") val invturnDays: BigDecimal? = null,
    @JsonProperty("ar_turn") val arTurn: BigDecimal? = null,
    @JsonProperty("arturn_days") val arturnDays: BigDecimal? = null,
    @JsonProperty("ca_turn") val caTurn: BigDecimal? = null,
    @JsonProperty("fa_turn") val faTurn: BigDecimal? = null,
    @JsonProperty("total_fa_trun") val totalFaTrun: BigDecimal? = null,
    @JsonProperty("assets_turn") val assetsTurn: BigDecimal? = null,
    @JsonProperty("turn_days") val turnDays: BigDecimal? = null,
    @JsonProperty("op_income") val opIncome: BigDecimal? = null,
    @JsonProperty("valuechange_income") val valuechangeIncome: BigDecimal? = null,
    @JsonProperty("interst_income") val interstIncome: BigDecimal? = null,
    @JsonProperty("daa") val daa: BigDecimal? = null,
    @JsonProperty("ebit") val ebit: BigDecimal? = null,
    @JsonProperty("ebitda") val ebitda: BigDecimal? = null,
    @JsonProperty("fcff") val fcff: BigDecimal? = null,
    @JsonProperty("fcfe") val fcfe: BigDecimal? = null,
    @JsonProperty("fixed_assets") val fixedAssets: BigDecimal? = null,
    @JsonProperty("rd_exp") val rdExp: BigDecimal? = null,
    @JsonProperty("netprofit_margin") val netprofitMargin: BigDecimal? = null,
    @JsonProperty("grossprofit_margin") val grossprofitMargin: BigDecimal? = null,
    @JsonProperty("cogs_of_sales") val cogsOfSales: BigDecimal? = null,
    @JsonProperty("expense_of_sales") val expenseOfSales: BigDecimal? = null,
    @JsonProperty("profit_to_gr") val profitToGr: BigDecimal? = null,
    @JsonProperty("saleexp_to_gr") val saleexpToGr: BigDecimal? = null,
    @JsonProperty("adminexp_of_gr") val adminexpOfGr: BigDecimal? = null,
    @JsonProperty("finaexp_of_gr") val finaexpOfGr: BigDecimal? = null,
    @JsonProperty("impai_ttm") val impaiTtm: BigDecimal? = null,
    @JsonProperty("gc_of_gr") val gcOfGr: BigDecimal? = null,
    @JsonProperty("op_of_gr") val opOfGr: BigDecimal? = null,
    @JsonProperty("ebit_of_gr") val ebitOfGr: BigDecimal? = null,
    @JsonProperty("profit_to_op") val profitToOp: BigDecimal? = null,
    @JsonProperty("profit_prefin_exp") val profitPrefinExp: BigDecimal? = null,
    @JsonProperty("non_op_profit") val nonOpProfit: BigDecimal? = null,
    @JsonProperty("op_to_ebt") val opToEbt: BigDecimal? = null,
    @JsonProperty("nop_to_ebt") val nopToEbt: BigDecimal? = null,
    @JsonProperty("ocf_to_profit") val ocfToProfit: BigDecimal? = null,
    @JsonProperty("opincome_of_ebt") val opincomeOfEbt: BigDecimal? = null,
    @JsonProperty("investincome_of_ebt") val investincomeOfEbt: BigDecimal? = null,
    @JsonProperty("n_op_profit_of_ebt") val nOpProfitOfEbt: BigDecimal? = null,
    @JsonProperty("tax_to_ebt") val taxToEbt: BigDecimal? = null,
    @JsonProperty("dtprofit_to_profit") val dtprofitToProfit: BigDecimal? = null,
    @JsonProperty("salescash_to_or") val salescashToOr: BigDecimal? = null,
    @JsonProperty("ocf_to_or") val ocfToOr: BigDecimal? = null,
    @JsonProperty("ocf_to_opincome") val ocfToOpincome: BigDecimal? = null,
    @JsonProperty("capitalized_to_da") val capitalizedToDa: BigDecimal? = null,
    @JsonProperty("roe") val roe: BigDecimal? = null,
    @JsonProperty("roe_waa") val roeWaa: BigDecimal? = null,
    @JsonProperty("roe_dt") val roeDt: BigDecimal? = null,
    @JsonProperty("roa") val roa: BigDecimal? = null,
    @JsonProperty("npta") val npta: BigDecimal? = null,
    @JsonProperty("roic") val roic: BigDecimal? = null,
    @JsonProperty("roe_yearly") val roeYearly: BigDecimal? = null,
    @JsonProperty("roa2_yearly") val roa2Yearly: BigDecimal? = null,
    @JsonProperty("roa_yearly") val roaYearly: BigDecimal? = null,
    @JsonProperty("roa_dp") val roaDp: BigDecimal? = null,
    @JsonProperty("roic_yearly") val roicYearly: BigDecimal? = null,
    @JsonProperty("roe_avg") val roeAvg: BigDecimal? = null,
    @JsonProperty("ca_to_assets") val caToAssets: BigDecimal? = null,
    @JsonProperty("nca_to_assets") val ncaToAssets: BigDecimal? = null,
    @JsonProperty("q_opincome") val qOpincome: BigDecimal? = null,
    @JsonProperty("q_investincome") val qInvestincome: BigDecimal? = null,
    @JsonProperty("q_dtprofit") val qDtprofit: BigDecimal? = null,
    @JsonProperty("q_eps") val qEps: BigDecimal? = null,
    @JsonProperty("q_netprofit_margin") val qNetprofitMargin: BigDecimal? = null,
    @JsonProperty("q_gsprofit_margin") val qGsprofitMargin: BigDecimal? = null,
    @JsonProperty("q_exp_to_sales") val qExpToSales: BigDecimal? = null,
    @JsonProperty("q_profit_to_gr") val qProfitToGr: BigDecimal? = null,
    @JsonProperty("q_saleexp_to_gr") val qSaleexpToGr: BigDecimal? = null,
    @JsonProperty("q_adminexp_to_gr") val qAdminexpToGr: BigDecimal? = null,
    @JsonProperty("q_finaexp_to_gr") val qFinaexpToGr: BigDecimal? = null,
    @JsonProperty("q_impair_to_gr_ttm") val qImpairToGrTtm: BigDecimal? = null,
    @JsonProperty("q_gc_to_gr") val qGcToGr: BigDecimal? = null,
    @JsonProperty("q_op_to_gr") val qOpToGr: BigDecimal? = null,
    @JsonProperty("q_roe") val qRoe: BigDecimal? = null,
    @JsonProperty("q_dt_roe") val qDtRoe: BigDecimal? = null,
    @JsonProperty("q_npta") val qNpta: BigDecimal? = null,
    @JsonProperty("q_opincome_to_ebt") val qOpincomeToEbt: BigDecimal? = null,
    @JsonProperty("q_investincome_to_ebt") val qInvestincomeToEbt: BigDecimal? = null,
    @JsonProperty("q_dtprofit_to_profit") val qDtprofitToProfit: BigDecimal? = null,
    @JsonProperty("q_salescash_to_or") val qSalescashToOr: BigDecimal? = null,
    @JsonProperty("q_ocf_to_sales") val qOcfToSales: BigDecimal? = null,
    @JsonProperty("q_ocf_to_or") val qOcfToOr: BigDecimal? = null,
    @JsonProperty("basic_eps_yoy") val basicEpsYoy: BigDecimal? = null,
    @JsonProperty("dt_eps_yoy") val dtEpsYoy: BigDecimal? = null,
    @JsonProperty("cfps_yoy") val cfpsYoy: BigDecimal? = null,
    @JsonProperty("op_yoy") val opYoy: BigDecimal? = null,
    @JsonProperty("ebt_yoy") val ebtYoy: BigDecimal? = null,
    @JsonProperty("netprofit_yoy") val netprofitYoy: BigDecimal? = null,
    @JsonProperty("dt_netprofit_yoy") val dtNetprofitYoy: BigDecimal? = null,
    @JsonProperty("ocf_yoy") val ocfYoy: BigDecimal? = null,
    @JsonProperty("roe_yoy") val roeYoy: BigDecimal? = null,
    @JsonProperty("bps_yoy") val bpsYoy: BigDecimal? = null,
    @JsonProperty("assets_yoy") val assetsYoy: BigDecimal? = null,
    @JsonProperty("eqt_yoy") val eqtYoy: BigDecimal? = null,
    @JsonProperty("tr_yoy") val trYoy: BigDecimal? = null,
    @JsonProperty("or_yoy") val orYoy: BigDecimal? = null,
    @JsonProperty("equity_yoy") val equityYoy: BigDecimal? = null,
    @JsonProperty("q_gr_yoy") val qGrYoy: BigDecimal? = null,
    @JsonProperty("q_gr_qoq") val qGrQoq: BigDecimal? = null,
    @JsonProperty("q_sales_yoy") val qSalesYoy: BigDecimal? = null,
    @JsonProperty("q_sales_qoq") val qSalesQoq: BigDecimal? = null,
    @JsonProperty("q_op_yoy") val qOpYoy: BigDecimal? = null,
    @JsonProperty("q_op_qoq") val qOpQoq: BigDecimal? = null,
    @JsonProperty("q_profit_yoy") val qProfitYoy: BigDecimal? = null,
    @JsonProperty("q_profit_qoq") val qProfitQoq: BigDecimal? = null,
    @JsonProperty("q_netprofit_yoy") val qNetprofitYoy: BigDecimal? = null,
    @JsonProperty("q_netprofit_qoq") val qNetprofitQoq: BigDecimal? = null,
    @JsonProperty("update_flag") val updateFlag: String? = null
)

/**
 * {"code":0,"msg":"获取关键指标成功",
 *  "data":{"items":[...],"total":7175,"truncated":false}}
 *
 * 全市场口径：一个期限返回所有股票，股票代码在每条的 item.tsCode 上。
 *
 * Python 侧该接口保留了可选的 ts_code 入参（单只股票口径），传了才会在 data 顶层回显 ts_code。
 * 同步场景固定走全市场口径、不传 ts_code，所以顶层不会出现该字段；
 * 这里仍加 ignoreUnknown 做兜底，避免上游日后新增顶层字段导致整包反序列化失败。
 *
 * truncated=true 表示返回行数触及 tushare 单次上限 12000，数据可能不完整。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AkshareStockIndicatorData(
    @JsonProperty("items") val items: List<AkshareStockIndicatorItem>? = null,
    @JsonProperty("total") val total: Int? = null,
    @JsonProperty("truncated") val truncated: Boolean? = null
)

data class AkshareStockIndicatorResponse(
    @JsonProperty("code") override val code: Int? = null,
    @JsonProperty("msg") override val msg: String? = null,
    @JsonProperty("data") val data: AkshareStockIndicatorData? = null
) : AkshareResponse

// ============================ 每日指标 get-stock-price（v2 / tushare daily_basic） ============================

/**
 * 实测真实结构：
 * {"code":0,"msg":"获取每日指标成功","data":{"items":[
 *   {"ts_code":"000001.SZ","trade_date":"20261209","close":12.08,"turnover_rate":0.6772,
 *    "turnover_rate_f":1.6103,"volume_ratio":1.03,"pe":5.4986,"pe_ttm":5.3915,"pb":0.4918,
 *    "ps":1.7835,"ps_ttm":1.7511,"dv_ratio":4.9504,"dv_ttm":5.0414,
 *    "total_share":1940591.8198,"float_share":1940568.4991,"free_share":816056.5553,
 *    "total_mv":23442349.1832,"circ_mv":23442067.4691}],"total":5580,"truncated":false}}
 *
 * 这是 tushare **daily_basic**（每日指标），不是 daily（日线）：
 * 只给收盘价 + 换手/量比 + PE/PB/PS/股息率 + 股本/市值，**没有开高低收、没有成交量额**。
 * 与 v1 的腾讯日线报文（[com.example.StocktKtService.model.reptilecall.AkshareStockPriceItem]）
 * 没有可复用的字段，所以是独立模型。
 *
 * 三个声明要点：
 * 1. 数值用 BigDecimal?：估值/股本要参与股息率与市值计算，Double 的二进制误差会累积；
 *    列类型也是 DECIMAL（见 建表sql/stock.sql 的 stock_price_daily_v2）。
 * 2. trade_date 保持 String：tushare 给的是 "YYYYMMDD" 文本，转换交给 service，
 *    模型只如实接收 —— 转不动的那一行由 service 跳过并计数，不会让整包反序列化失败。
 * 3. @JsonIgnoreProperties(ignoreUnknown = true)：Python 侧开了 extra="allow"，
 *    tushare 新增列会原样透传，模型不认识的键必须忽略。
 *
 * 单位一律是上游原始口径，**不做换算**：股本与市值是万股 / 万元，比例字段是百分数（%）。
 * 亏损股 pe / pe_ttm 是 null（不是 0），故全部可空。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AkshareStockPriceItem(
    @JsonProperty("ts_code") val tsCode: String? = null,
    @JsonProperty("trade_date") val tradeDate: String? = null,
    @JsonProperty("close") val close: BigDecimal? = null,
    // —— 换手与量比 ——
    @JsonProperty("turnover_rate") val turnoverRate: BigDecimal? = null,
    @JsonProperty("turnover_rate_f") val turnoverRateF: BigDecimal? = null,
    @JsonProperty("volume_ratio") val volumeRatio: BigDecimal? = null,
    // —— 估值 ——
    @JsonProperty("pe") val pe: BigDecimal? = null,
    @JsonProperty("pe_ttm") val peTtm: BigDecimal? = null,
    @JsonProperty("pb") val pb: BigDecimal? = null,
    @JsonProperty("ps") val ps: BigDecimal? = null,
    @JsonProperty("ps_ttm") val psTtm: BigDecimal? = null,
    @JsonProperty("dv_ratio") val dvRatio: BigDecimal? = null,
    @JsonProperty("dv_ttm") val dvTtm: BigDecimal? = null,
    // —— 股本与市值（万股 / 万元） ——
    @JsonProperty("total_share") val totalShare: BigDecimal? = null,
    @JsonProperty("float_share") val floatShare: BigDecimal? = null,
    @JsonProperty("free_share") val freeShare: BigDecimal? = null,
    @JsonProperty("total_mv") val totalMv: BigDecimal? = null,
    @JsonProperty("circ_mv") val circMv: BigDecimal? = null
)

/**
 * truncated=true 表示返回行数触及 tushare 单次上限 6000（跨多日 × 全市场时会触发，
 * 实测跨 2 天就触顶），此时数据可能被静默截断，应改成按 trade_date 单日同步。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AkshareStockPriceData(
    @JsonProperty("items") val items: List<AkshareStockPriceItem>? = null,
    @JsonProperty("total") val total: Int? = null,
    @JsonProperty("truncated") val truncated: Boolean? = null
)

data class AkshareStockPriceResponse(
    @JsonProperty("code") override val code: Int? = null,
    @JsonProperty("msg") override val msg: String? = null,
    @JsonProperty("data") val data: AkshareStockPriceData? = null
) : AkshareResponse


// ============================ 历史股东户数 get-shareholder-total（v2 / tushare stk_holdernumber） ============================

/**
 * 实测真实结构：
 * {"code":0,"msg":"获取股东户数成功","data":{"items":[
 *   {"ts_code":"600519.SH","ann_date":"20261031","end_date":"20260930","holder_num":278364},
 *   ...],"total":108,"truncated":false}}
 *
 * 只有 4 个字段，比 v1 的股东户数报文（13 个字段：区间涨跌幅、户均市值、总股本…）少得多：
 * v1 那些指标是东财汇总后的衍生值，tushare 这个接口只给原始户数，衍生指标要自己算。
 *
 * end_date 是**截止日期（报告期末）**，ann_date 是**公告日期**，两者含义不同：
 * 唯一键用 end_date，按公告日区间分批拉取只影响「拉哪些行」，不影响「怎么落库」。
 *
 * holderNum 用 Long? 而不是 Int?：户数理论上不会超过 Int 上限，但列类型是 BIGINT，
 * 声明一致省得以后换成市值/股本这类字段时再来改类型。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AkshareShareholderTotalItem(
    @JsonProperty("ts_code") val tsCode: String? = null,
    @JsonProperty("ann_date") val annDate: String? = null,
    @JsonProperty("end_date") val endDate: String? = null,
    @JsonProperty("holder_num") val holderNum: Long? = null
)

/** truncated=true 表示触及上游单次上限 5500 行（实测值），应缩小公告日区间或改用 ts_code 精确定位 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AkshareShareholderTotalData(
    @JsonProperty("items") val items: List<AkshareShareholderTotalItem>? = null,
    @JsonProperty("total") val total: Int? = null,
    @JsonProperty("truncated") val truncated: Boolean? = null
)

data class AkshareShareholderTotalResponse(
    @JsonProperty("code") override val code: Int? = null,
    @JsonProperty("msg") override val msg: String? = null,
    @JsonProperty("data") val data: AkshareShareholderTotalData? = null
) : AkshareResponse


// ============================ 分红送股 get-share-out-bonus（v2 / tushare dividend） ============================

/**
 * 实测真实结构：
 * {"code":0,"msg":"获取分红送股数据成功","data":{"items":[
 *   {"ts_code":"600519.SH","end_date":"20251231","ann_date":"20260417","div_proc":"实施",
 *    "stk_div":0.0,"cash_div":23.957,"cash_div_tax":28.02423,
 *    "record_date":"20260619","ex_date":"20260622","pay_date":"20260622"}],...}}
 *
 * 同一 end_date（分红年度）会有多条 div_proc：预披露 / 预案 / 股东大会通过 / 实施。
 * **要取最终方案必须筛 div_proc="实施"** —— 预案阶段的 cash_div 常常是 0 或旧值。
 *
 * 日期字段全部保持 String：tushare 只在方案走到对应节点时才填该日期，
 * 未到节点就是 null。这里的 null 是业务语义（还没发生），不是脏数据，
 * 所以 service 不会因为日期为空跳过整行 —— 只有 end_date 缺失才跳过。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AkshareShareOutBonusItem(
    @JsonProperty("ts_code") val tsCode: String? = null,
    @JsonProperty("end_date") val endDate: String? = null,
    @JsonProperty("ann_date") val annDate: String? = null,
    @JsonProperty("div_proc") val divProc: String? = null,
    @JsonProperty("stk_div") val stkDiv: BigDecimal? = null,
    @JsonProperty("stk_bo_rate") val stkBoRate: BigDecimal? = null,
    @JsonProperty("stk_co_rate") val stkCoRate: BigDecimal? = null,
    @JsonProperty("cash_div") val cashDiv: BigDecimal? = null,
    @JsonProperty("cash_div_tax") val cashDivTax: BigDecimal? = null,
    @JsonProperty("record_date") val recordDate: String? = null,
    @JsonProperty("ex_date") val exDate: String? = null,
    @JsonProperty("pay_date") val payDate: String? = null,
    @JsonProperty("div_listdate") val divListdate: String? = null,
    @JsonProperty("imp_ann_date") val impAnnDate: String? = null,
    @JsonProperty("base_date") val baseDate: String? = null,
    @JsonProperty("base_share") val baseShare: BigDecimal? = null
)

/** truncated=true 表示触及上游单次上限 3000 行，应加 ts_code 或具体公告日/登记日后分批取 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AkshareShareOutBonusData(
    @JsonProperty("items") val items: List<AkshareShareOutBonusItem>? = null,
    @JsonProperty("total") val total: Int? = null,
    @JsonProperty("truncated") val truncated: Boolean? = null
)

data class AkshareShareOutBonusResponse(
    @JsonProperty("code") override val code: Int? = null,
    @JsonProperty("msg") override val msg: String? = null,
    @JsonProperty("data") val data: AkshareShareOutBonusData? = null
) : AkshareResponse
