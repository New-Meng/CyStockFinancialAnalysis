package com.example.StocktKtService.model.reptilecallv2.query

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import io.swagger.v3.oas.annotations.media.Schema

/**
 * v2 股票基础信息条目（股票列表查询出参，对应表 stock_code_name_v2）。
 *
 * 字段与 tushare stock_basic 的 17 个原生字段一一对应，不做转换；
 * 上市/退市日期保持接口原始的 YYYYMMDD 字符串（表列也是 VARCHAR(8)）。
 * 分页外壳复用公共的 PageResult，不在此重复定义 total/page/size/pages。
 *
 * 另附 6 个申万一/二/三级行业字段（swL1Code / swL1Name / ...）：仅股票列表查询 LEFT JOIN
 * stock_industry_member_v2 带出，非列表场景（图表/报表 basic 块）为空时不序列化（NON_NULL）。
 */
@Schema(description = "股票基础信息（v2）")
data class StockBasicItem(
    @get:Schema(description = "TS 代码（带交易所后缀）", example = "600519.SH")
    val tsCode: String,

    @get:Schema(description = "股票代码（不带交易所后缀）", example = "600519")
    val symbol: String,

    @get:Schema(description = "股票名称", example = "贵州茅台")
    val name: String,

    @get:Schema(description = "地域", example = "贵州")
    val area: String? = null,

    @get:Schema(description = "所属行业", example = "白酒")
    val industry: String? = null,

    @get:Schema(description = "股票全称", example = "贵州茅台酒股份有限公司")
    val fullname: String? = null,

    @get:Schema(description = "英文全称", example = "Kweichow Moutai Co., Ltd.")
    val enname: String? = null,

    @get:Schema(description = "拼音缩写", example = "gzmt")
    val cnspell: String? = null,

    @get:Schema(description = "市场类型：主板 / 创业板 / 科创板 / CDR / 北交所", example = "主板")
    val market: String? = null,

    @get:Schema(description = "交易所：SSE / SZSE / BSE", example = "SSE")
    val exchange: String? = null,

    @get:Schema(description = "交易货币，如 CNY", example = "CNY")
    val currType: String? = null,

    @get:Schema(description = "上市状态：L 上市 / D 退市 / G 过会未交易 / P 暂停上市 / UN 未上市", example = "L")
    val listStatus: String? = null,

    @get:Schema(description = "上市日期，原始格式 YYYYMMDD", example = "20010827")
    val listDate: String? = null,

    @get:Schema(description = "退市日期，原始格式 YYYYMMDD", example = "20200101")
    val delistDate: String? = null,

    // Kotlin 对 is 开头的属性生成 isHs() 而不是 getIsHs()，Jackson 默认不认作 String 属性，必须显式声明
    @get:JsonProperty("isHs")
    @get:Schema(description = "是否沪深港通标的：N 否 / H 沪股通 / S 深股通", example = "H")
    val isHs: String? = null,

    @get:Schema(description = "实控人名称", example = "贵州省人民政府国有资产监督管理委员会")
    val actName: String? = null,

    @get:Schema(description = "实控人企业性质（列 act_ent_type）", example = "地方国有企业")
    val actEntType: String? = null,

    // 以下 6 个申万行业字段仅股票列表查询（stock/list）通过 LEFT JOIN stock_industry_member_v2 带出；
    // 图表 / 报表接口的 basic 块不查申万归属，这里为 null 时用 NON_NULL 直接不输出，避免误读为「该股无申万行业」
    @get:JsonInclude(JsonInclude.Include.NON_NULL)
    @get:Schema(description = "申万一级行业指数代码（当前归属，如 801010.SI；列表接口关联成分股表带出，无归属时不返回）", example = "801010.SI")
    val swL1Code: String? = null,

    @get:JsonInclude(JsonInclude.Include.NON_NULL)
    @get:Schema(description = "申万一级行业名称", example = "农林牧渔")
    val swL1Name: String? = null,

    @get:JsonInclude(JsonInclude.Include.NON_NULL)
    @get:Schema(description = "申万二级行业指数代码（如 801016.SI）", example = "801016.SI")
    val swL2Code: String? = null,

    @get:JsonInclude(JsonInclude.Include.NON_NULL)
    @get:Schema(description = "申万二级行业名称", example = "种植业")
    val swL2Name: String? = null,

    @get:JsonInclude(JsonInclude.Include.NON_NULL)
    @get:Schema(description = "申万三级行业指数代码（如 850111.SI）", example = "850111.SI")
    val swL3Code: String? = null,

    @get:JsonInclude(JsonInclude.Include.NON_NULL)
    @get:Schema(description = "申万三级行业名称", example = "种子")
    val swL3Name: String? = null
) {
    companion object {
        /** 实体 → 出参的统一转换，股票列表接口与图表接口的 basic 块共用，避免两处字段映射不一致 */
        fun from(entity: com.example.StocktKtService.mybatis.entity.reptilecallv2.StockCodeNameEntity): StockBasicItem =
            StockBasicItem(
                tsCode = entity.tsCode,
                symbol = entity.symbol,
                name = entity.name,
                area = entity.area,
                industry = entity.industry,
                fullname = entity.fullname,
                enname = entity.enname,
                cnspell = entity.cnspell,
                market = entity.market,
                exchange = entity.exchange,
                currType = entity.currType,
                listStatus = entity.listStatus,
                listDate = entity.listDate,
                delistDate = entity.delistDate,
                isHs = entity.isHs,
                actName = entity.actName,
                actEntType = entity.actEntType,
                swL1Code = entity.swL1Code,
                swL1Name = entity.swL1Name,
                swL2Code = entity.swL2Code,
                swL2Name = entity.swL2Name,
                swL3Code = entity.swL3Code,
                swL3Name = entity.swL3Name
            )
    }
}

/**
 * 非交易日数据点的落位口径（股东户数、关键指标共用）：
 *
 *  - END：按业务日期（报告期末 end_date）落位，取「不晚于该日的最近交易日」（向下取整）。直观，适合大多数图表；
 *  - ANN：按公告日（ann_date，缺失时回退 end_date）落位，取「不早于该日的第一个交易日」（向上取整）。
 *    公告日往往落在非交易日（周末/盘后），取之后的第一个交易日，避免「公告前图上就已经有了」的未来函数。
 *
 * 分红送股的落位口径固定为「除权除息日向下取整到最近交易日」，不受本参数影响。
 */
@Schema(description = "图表数据点落位口径：END 按报告期末 / ANN 按公告日")
enum class IndicatorDateType {

    @Schema(description = "按报告期末 end_date 落位：取不晚于该日的最近交易日（默认）")
    END,

    @Schema(description = "按公告日 ann_date 落位：取不早于该日的第一个交易日；ann_date 为空时回退 end_date")
    ANN;

    companion object {
        /** 入参解析：空 → END；只认 end / ann（大小写不敏感），其余 400 */
        fun parse(raw: String?): IndicatorDateType {
            val text = raw?.trim()?.uppercase().orEmpty()
            if (text.isEmpty()) return END
            return values().firstOrNull { it.name == text }
                ?: throw com.example.StocktKtService.common.exception.BizException.badRequest(
                    "不支持的 indicatorDateType：$raw，可选值：END / ANN（分别对应 end / ann）"
                )
        }
    }
}

/**
 * 图表基准序列的一个价格点（来自 stock_price_daily_v2，按 trade_date 升序）。
 *
 * 注意：close 是**不复权**当日收盘价（daily_basic 口径），长期看除权除息日会跳空，
 * 这是数据本身的口径，不是接口算错；表里没有开高低收，因此不能拿来画 K 线。
 */
@Schema(description = "股价基准点（每日指标 v2，不复权收盘价）")
data class StockPricePoint(
    @get:Schema(description = "交易日（yyyy-MM-dd）", example = "2026-12-24")
    val tradeDate: String,

    @get:Schema(description = "当日收盘价（元，不复权）", example = "1450.00")
    val close: java.math.BigDecimal? = null,

    @get:Schema(description = "换手率（%）", example = "0.35")
    val turnoverRate: java.math.BigDecimal? = null,

    @get:Schema(description = "换手率（%，自由流通股：成交量 / 自由流通股数）", example = "0.82")
    val turnoverRateF: java.math.BigDecimal? = null,

    @get:Schema(description = "量比（VOL/MA）", example = "1.02")
    val volumeRatio: java.math.BigDecimal? = null,

    @get:Schema(description = "市盈率（总市值 / 净利润，最新年报；亏损为 null）", example = "23.1")
    val pe: java.math.BigDecimal? = null,

    @get:Schema(description = "市盈率 TTM（亏损为 null）", example = "22.5")
    val peTtm: java.math.BigDecimal? = null,

    @get:Schema(description = "市净率", example = "8.1")
    val pb: java.math.BigDecimal? = null,

    @get:Schema(description = "市销率（总市值 / 营业收入，最新年报）", example = "5.2")
    val ps: java.math.BigDecimal? = null,

    @get:Schema(description = "市销率 TTM", example = "5.0")
    val psTtm: java.math.BigDecimal? = null,

    @get:Schema(description = "股息率（%，除息日在去年期间的派现）", example = "3.1")
    val dvRatio: java.math.BigDecimal? = null,

    @get:Schema(description = "股息率 TTM（%）", example = "3.1")
    val dvTtm: java.math.BigDecimal? = null,

    @get:Schema(description = "总股本（万股）", example = "125619.78")
    val totalShare: java.math.BigDecimal? = null,

    @get:Schema(description = "流通股本（万股）", example = "125619.78")
    val floatShare: java.math.BigDecimal? = null,

    @get:Schema(description = "自由流通股本（万股）", example = "80000.00")
    val freeShare: java.math.BigDecimal? = null,

    @get:Schema(description = "总市值（万元）", example = "182000000")
    val totalMv: java.math.BigDecimal? = null,

    @get:Schema(description = "流通市值（万元）", example = "182000000")
    val circMv: java.math.BigDecimal? = null
)

/**
 * 分红送股事件点：只返回 div_proc = '实施' 的最终方案（同一年度还有预披露/预案/股东大会通过，均不返回）。
 *
 * rawDate = ex_date，缺失时回退 record_date（SQL 也按 COALESCE(ex_date, record_date) 筛区间）；
 * alignDate = 不晚于 rawDate 的最近交易日，前端直接按 alignDate 在基准轴上打点。
 */
@Schema(description = "分红送股事件点（仅实施进度）")
data class StockDividendPoint(
    @get:Schema(description = "分红年度（报告期末，yyyy-MM-dd）", example = "2024-12-31")
    val endDate: String,

    @get:Schema(description = "实施进度，固定为「实施」", example = "实施")
    val divProc: String,

    @get:Schema(description = "除权除息日（yyyy-MM-dd）", example = "2025-06-20")
    val exDate: String? = null,

    @get:Schema(description = "股权登记日（yyyy-MM-dd）", example = "2025-06-19")
    val recordDate: String? = null,

    @get:Schema(description = "事件原始日期：ex_date，缺失时为 record_date", example = "2025-06-20")
    val rawDate: String,

    @get:Schema(description = "对齐后的交易日（不晚于 rawDate 的最近交易日）；基准区间内无可落位交易日时为 null", example = "2025-06-20")
    val alignDate: String? = null,

    @get:Schema(description = "每股送转合计（股）", example = "0")
    val stkDiv: java.math.BigDecimal? = null,

    @get:Schema(description = "每股送股比例（股）", example = "0")
    val stkBoRate: java.math.BigDecimal? = null,

    @get:Schema(description = "每股转增比例（股）", example = "0")
    val stkCoRate: java.math.BigDecimal? = null,

    @get:Schema(description = "每股分红（税后，元）", example = "23.88")
    val cashDiv: java.math.BigDecimal? = null,

    @get:Schema(description = "每股分红（税前，元）", example = "26.53")
    val cashDivTax: java.math.BigDecimal? = null,

    @get:Schema(description = "现金分红总额（元，税前：每股派现×股权登记日前最近交易日总股本）；指标表未回填本报告期衍生指标时为 null", example = "1959000000")
    val fenhongtotal: java.math.BigDecimal? = null,

    @get:Schema(description = "分红率（%）：现金分红总额/同期归母净利润×100；指标表未回填本报告期衍生指标时为 null", example = "82.92")
    val fenhonglv: java.math.BigDecimal? = null
)

/** 历史股东户数点（stock_shareholder_total_v2，按报告期末筛选区间） */
@Schema(description = "历史股东户数点")
data class StockShareholderPoint(
    @get:Schema(description = "截止日期（报告期末，yyyy-MM-dd）", example = "2025-03-31")
    val endDate: String,

    @get:Schema(description = "公告日期（yyyy-MM-dd），可能为空", example = "2025-04-25")
    val annDate: String? = null,

    @get:Schema(description = "对齐后的交易日：END 口径取不晚于 end_date 的最近交易日；ANN 口径取不早于公告日的第一个交易日；无可落位交易日时为 null", example = "2025-03-31")
    val alignDate: String? = null,

    @get:Schema(description = "股东户数；上游偶发空值时原样返回 null（不等于 0）", example = "185000")
    val holderNum: Long? = null
)

/** 财务关键指标点（stock_financial_indicator_v2，按报告期末筛选区间） */
@Schema(description = "财务关键指标点")
data class StockIndicatorPoint(
    @get:Schema(description = "报告期（yyyy-MM-dd）", example = "2024-12-31")
    val endDate: String,

    @get:Schema(description = "公告日期（yyyy-MM-dd），可能为空", example = "2025-03-28")
    val annDate: String? = null,

    @get:Schema(description = "对齐后的交易日：END 口径取不晚于 end_date 的最近交易日；ANN 口径取不早于公告日（缺失时回退 end_date）的第一个交易日；无可落位交易日时为 null", example = "2024-12-31")
    val alignDate: String? = null,

    @get:Schema(description = "本次请求的指标值，key 为 metrics 入参里的字段名（snake_case），缺失值为 null；单位沿用 tushare 原值不做换算")
    val values: Map<String, java.math.BigDecimal?> = emptyMap()
)

/**
 * 单只股票图表聚合出参（GET /api/v2/reptile/stock/chart）。
 *
 * 以 priceSeries 为基准 X 轴（每个交易日一个点），其余三块各自带 rawDate / alignDate：
 *  - dividends：按 alignDate 在基准轴上打分红事件点；
 *  - shareholders / indicators：按 alignDate（由 indicatorDateType 决定落位口径）挂在基准轴上，
 *    可用第二个 Y 轴或 markPoint 展示。
 * 频率不同，点数是「日线 >> 季度指标/股东户数 > 年度分红」的量级差，前端不要塞进同一个 Y 轴。
 */
@Schema(description = "单只股票图表聚合数据（股价基准 + 分红 + 股东户数 + 关键指标）")
data class StockChartData(
    @get:Schema(description = "股票基础信息")
    val basic: StockBasicItem,

    @get:Schema(description = "生效的查询起始日期（yyyy-MM-dd）：入参为空时默认 endDate 往前 3 年", example = "2023-12-25")
    val startDate: String,

    @get:Schema(description = "生效的查询结束日期（yyyy-MM-dd）：入参为空时默认今天", example = "2026-12-25")
    val endDate: String,

    @get:Schema(description = "生效的落位口径：END / ANN", example = "END")
    val indicatorDateType: String,

    @get:Schema(description = "生效的指标字段列表（metrics 入参解析结果，空时取默认值）", example = "[\"eps\",\"roe\",\"netprofit_yoy\",\"debt_to_assets\"]")
    val metrics: List<String>,

    @get:Schema(description = "股价基准序列（按 trade_date 升序，不复权收盘价）")
    val priceSeries: List<StockPricePoint>,

    @get:Schema(description = "分红送股事件点（仅 div_proc='实施'，按除权除息日筛区间并升序）")
    val dividends: List<StockDividendPoint>,

    @get:Schema(description = "历史股东户数（按报告期末筛区间并升序）")
    val shareholders: List<StockShareholderPoint>,

    @get:Schema(description = "财务关键指标（按报告期末筛区间并升序）")
    val indicators: List<StockIndicatorPoint>
)

/**
 * 单只股票财务三大报表历史数据（GET /api/v2/reptile/stock/statements）。
 *
 * 三张表都按报告期末 end_date 筛选 [startDate, endDate] 闭区间（不是公告日），每个列表内按
 * end_date 升序、report_type 升序。行数据为整行 Map：key 是 tushare 原生 snake_case 字段名
 * （与上游报文、表列名一致），日期列（ann_date / f_ann_date / end_date）统一为 yyyy-MM-dd 字符串，
 * 数值列保持 JSON 数字；已剔除 id / created_at / updated_at 三个内部列。
 * 同一报告期可能同时存在 report_type=1（合并报表）与 report_type=2（单季合并），由前端按需取用。
 */
@Schema(description = "单只股票财务三大报表历史数据（v2）")
data class StockStatementsData(
    @get:Schema(description = "股票基础信息")
    val basic: StockBasicItem,

    @get:Schema(description = "生效的查询起始日期（yyyy-MM-dd）：入参为空时默认 2015-01-01", example = "2015-01-01")
    val startDate: String,

    @get:Schema(description = "生效的查询结束日期（yyyy-MM-dd）：入参为空时默认今天", example = "2026-12-26")
    val endDate: String,

    @get:Schema(description = "利润表历史（stock_income_statement_v2，按报告期末筛区间并升序）")
    val incomeStatements: List<Map<String, Any?>>,

    @get:Schema(description = "资产负债表历史（stock_balance_sheet_v2，按报告期末筛区间并升序）")
    val balanceSheets: List<Map<String, Any?>>,

    @get:Schema(description = "现金流量表历史（stock_cashflow_statement_v2，按报告期末筛区间并升序）")
    val cashflowStatements: List<Map<String, Any?>>
)
