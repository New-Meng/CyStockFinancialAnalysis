package com.example.StocktKtService.model.reptilecall

import com.fasterxml.jackson.annotation.JsonProperty
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * 三方 Python 爬虫服务的报文模型（与 AkshareClient 一一对应）。
 *
 * 通用约定，五个接口全部适用：
 * 1. 外层恒为 {"code":0,"msg":"...","data":{...}}，成功标志是 code == 0，不是 HTTP 200；
 * 2. data 是对象，真正的数组在 data.items 里；
 * 3. 数值字段一律声明成 BigDecimal / Long，不用 Double，避免金额进来就带上浮点误差；
 * 4. 日期字段（股东户数 end_date、分红各日期、日线 date）刻意声明成 String 再手工解析：
 *    Python 侧是 pandas 的 Timestamp，序列化出来可能是 "2025-01-02" 也可能是
 *    "2025-01-02T00:00:00"，直接映射成 LocalDate 会因格式不符整体反序列化失败；
 * 5. 字符串里的占位符 "--" 在服务层统一转 null，不在模型层做，模型只负责如实接收。
 *
 * 这组类是内部模型，只用于 AkshareClient 反序列化，不对外暴露；
 * 对外出参一律是同包下的 SyncResult。
 */

/** 三方统一响应外壳：只有 code / msg 是两个字段各接口都有的，data 由各接口自己的模型承载 */
interface AkshareResponse {
    val code: Int?
    val msg: String?
}

// ============================ 股票列表 get-stock-list ============================

/**
 * 实测真实结构：
 * {"code":0,"msg":"获取股票列表成功","data":{"items":[...],"total":5658}}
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

/** 三方原始结构，只用于接收，不对外暴露 */
data class AkshareStockItem(
    @JsonProperty("code") val code: String = "",
    @JsonProperty("name") val name: String = "",
    @JsonProperty("type") val type: String = "",
    // 交易所英文代码，和名称
    @JsonProperty("bourse") val bourse: String = "",
    @JsonProperty("bourse_name") val bourseName: String = ""
)

// ============================ 股东户数 get-shareholder-total ============================

/**
 * {"code":0,"msg":"获取股东总数成功","data":{"symbol":"600519","items":[...],"total":38}}
 *
 * items 是从最新往最早的股东户数明细（按 end_date 倒序），每期一条。
 */
data class AkshareShareholderTotalResponse(
    @JsonProperty("code") override val code: Int? = null,
    @JsonProperty("msg") override val msg: String? = null,
    @JsonProperty("data") val data: AkshareShareholderTotalData? = null
) : AkshareResponse

data class AkshareShareholderTotalData(
    @JsonProperty("symbol") val symbol: String = "",
    @JsonProperty("items") val items: List<AkshareShareholderTotalItem>? = null,
    @JsonProperty("total") val total: Int? = null
)

/**
 * 股东户数单条明细。字段名对应 Python 侧 SHAREHOLDER_TOTAL_COLUMN_MAP 的英文键，
 * 原始中文列名（股东户数-本次 等）已在 Python 服务里改写过，这里不需要再映射。
 */
data class AkshareShareholderTotalItem(
    @JsonProperty("end_date") val endDate: String? = null,
    @JsonProperty("interval_change_rate") val intervalChangeRate: BigDecimal? = null,
    @JsonProperty("holder_num") val holderNum: Long? = null,
    @JsonProperty("prev_holder_num") val prevHolderNum: Long? = null,
    @JsonProperty("holder_num_change") val holderNumChange: Long? = null,
    @JsonProperty("holder_num_ratio") val holderNumRatio: BigDecimal? = null,
    @JsonProperty("avg_market_cap") val avgMarketCap: BigDecimal? = null,
    @JsonProperty("avg_hold_num") val avgHoldNum: BigDecimal? = null,
    @JsonProperty("total_market_cap") val totalMarketCap: BigDecimal? = null,
    @JsonProperty("total_shares") val totalShares: BigDecimal? = null,
    @JsonProperty("share_change") val shareChange: Long? = null,
    @JsonProperty("change_reason") val changeReason: String? = null,
    @JsonProperty("notice_date") val noticeDate: String? = null,
    @JsonProperty("code") val code: String? = null,
    @JsonProperty("name") val name: String? = null
)

// ============================ 指定日期股价 get-stock-price ============================

/**
 * {"code":0,"msg":"获取指定时间的股价成功",
 *  "data":{"symbol":"600519","adjust":"","start_date":"20250101","end_date":"20250110","items":[...]}}
 *
 * 注意 items 是 akshare 的原始行情表，列名是英文 date/open/close/high/low/volume/turnover/amount，
 * Python 侧没有做改名（StockPriceData.items 声明为 list[dict]），所以这里按原列名接。
 */
data class AkshareStockPriceResponse(
    @JsonProperty("code") override val code: Int? = null,
    @JsonProperty("msg") override val msg: String? = null,
    @JsonProperty("data") val data: AkshareStockPriceData? = null
) : AkshareResponse

data class AkshareStockPriceData(
    @JsonProperty("symbol") val symbol: String = "",
    @JsonProperty("adjust") val adjust: String = "",
    @JsonProperty("start_date") val startDate: String? = null,
    @JsonProperty("end_date") val endDate: String? = null,
    @JsonProperty("items") val items: List<AkshareStockPriceItem>? = null
)

/**
 * 单日行情。
 *
 * turnover 是换手率的小数形式（0.0123 表示 1.23%），不是百分数；
 * volume 单位是手，amount 单位是元（腾讯日线口径）。
 */
data class AkshareStockPriceItem(
    @JsonProperty("date") val date: String? = null,
    @JsonProperty("open") val open: BigDecimal? = null,
    @JsonProperty("close") val close: BigDecimal? = null,
    @JsonProperty("high") val high: BigDecimal? = null,
    @JsonProperty("low") val low: BigDecimal? = null,
    @JsonProperty("volume") val volume: BigDecimal? = null,
    @JsonProperty("turnover") val turnover: BigDecimal? = null,
    @JsonProperty("amount") val amount: BigDecimal? = null
)

// ============================ 关键指标 stock-data-single ============================

/**
 * {"code":0,"msg":"获取关键指标成功",
 *  "data":{"symbol":"600519","market":"CN","indicator":"按报告期","items":[...],"meta":{...}}}
 *
 * items 是长表：一行 = 一个报告期 × 一个指标，所以单只股票动辄上千行。
 * 用 (report_date, metric_name) 做幂等键，落库后才好按报告期透视。
 */
data class AkshareStockQuoteResponse(
    @JsonProperty("code") override val code: Int? = null,
    @JsonProperty("msg") override val msg: String? = null,
    @JsonProperty("data") val data: AkshareStockQuoteData? = null
) : AkshareResponse

data class AkshareStockQuoteData(
    @JsonProperty("symbol") val symbol: String = "",
    @JsonProperty("market") val market: String = "",
    @JsonProperty("indicator") val indicator: String = "",
    @JsonProperty("items") val items: List<AkshareStockQuoteItem>? = null,
    @JsonProperty("meta") val meta: AkshareStockQuoteMeta? = null
)

/**
 * 关键指标单行。
 *
 * value 与 single 都是**字符串**（Python 侧原样透传 akshare 的字符串数值），
 * 空值可能是 ""、也可能是 "--"，落库前统一用 toDecimalOrNull() 转 BigDecimal。
 *
 * 口径提醒：value 是报告期累计值（YTD），single 是单季值；
 * 资产负债率、每股净资产这类时点/存量指标的 single 恒为空字符串，属正常现象。
 */
data class AkshareStockQuoteItem(
    @JsonProperty("report_date") val reportDate: String? = null,
    @JsonProperty("report_name") val reportName: String? = null,
    @JsonProperty("report_period") val reportPeriod: String? = null,
    @JsonProperty("quarter_name") val quarterName: String? = null,
    @JsonProperty("metric_name") val metricName: String? = null,
    @JsonProperty("value") val value: String? = null,
    @JsonProperty("single") val single: String? = null,
    @JsonProperty("yoy") val yoy: String? = null,
    @JsonProperty("mom") val mom: String? = null,
    @JsonProperty("single_yoy") val singleYoY: String? = null
)

data class AkshareStockQuoteMeta(
    @JsonProperty("source") val source: String? = null,
    @JsonProperty("note") val note: String? = null
)

// ============================ 历史分红 get-share-out-bonus ============================

/**
 * {"code":0,"msg":"获取历史分红数据成功","data":{"symbol":"600519","items":[...]}}
 *
 * 三个已知脏数据点，落库时按「如实存、可筛选」处理，不做静默丢弃：
 * 1. report_period 混格式：既有 "2025年报"/"2025三季报"，也有 "2023-11-21"（临时分红按公告日标记）；
 * 2. total_bonus / dividend_payout_ratio / pre_tax_dividend_yield 是带单位的文本（"7.07亿"/"35.86%"），
 *    所以列类型是 VARCHAR 而不是 DECIMAL —— 强行转数值会丢量纲；
 * 3. 空值是字符串 "--"，不是 null。
 */
data class AkshareShareOutBonusResponse(
    @JsonProperty("code") override val code: Int? = null,
    @JsonProperty("msg") override val msg: String? = null,
    @JsonProperty("data") val data: AkshareShareOutBonusData? = null
) : AkshareResponse

data class AkshareShareOutBonusData(
    @JsonProperty("symbol") val symbol: String = "",
    @JsonProperty("items") val items: List<AkshareShareOutBonusItem>? = null
)

data class AkshareShareOutBonusItem(
    @JsonProperty("report_period") val reportPeriod: String? = null,
    @JsonProperty("board_date") val boardDate: String? = null,
    @JsonProperty("shareholder_meeting_notice_date") val shareholderMeetingNoticeDate: String? = null,
    @JsonProperty("implementation_notice_date") val implementationNoticeDate: String? = null,
    @JsonProperty("bonus_plan") val bonusPlan: String? = null,
    @JsonProperty("a_share_record_date") val aShareRecordDate: String? = null,
    @JsonProperty("a_share_ex_dividend_date") val aShareExDividendDate: String? = null,
    @JsonProperty("total_bonus") val totalBonus: String? = null,
    @JsonProperty("plan_progress") val planProgress: String? = null,
    @JsonProperty("dividend_payout_ratio") val dividendPayoutRatio: String? = null,
    @JsonProperty("pre_tax_dividend_yield") val preTaxDividendYield: String? = null
)

// ============================ 解析辅助 ============================

/**
 * 把三方的字符串空值统一成 null。
 *
 * 除了 "" 和空白，还要挡住 akshare 的几种「假空值」：
 * "--"（分红/股东户数的占位符）、"nan"（pandas 转出来的）、"null"（上游序列化兜底）。
 */
internal fun String?.nullIfPlaceholder(): String? {
    val text = this?.trim() ?: return null
    if (text.isEmpty()) return null
    if (text == "--" || text == "-" || text == "—") return null
    if (text.equals("nan", ignoreCase = true) || text.equals("null", ignoreCase = true)) return null
    return text
}

/** 字符串数值转 BigDecimal，空值/占位符/非法数值一律返回 null，绝不抛异常打断整批同步 */
internal fun String?.toDecimalOrNull(): BigDecimal? {
    val text = nullIfPlaceholder() ?: return null
    return try {
        BigDecimal(text)
    } catch (e: NumberFormatException) {
        null
    }
}

/**
 * 字符串日期转 LocalDate。
 *
 * 只截取日期部分，兼容 "2025-01-02"、"2025-01-02T00:00:00"、"2025-01-02 00:00:00" 三种写法；
 * "/" 分隔符也顺手归一化（akshare 某些接口会返回 2025/01/02）。
 * 解析不出来返回 null，由调用方决定是跳过该行还是报错。
 */
internal fun String?.toLocalDateOrNull(): LocalDate? {
    val text = nullIfPlaceholder() ?: return null
    val head = text.substringBefore('T').substringBefore(' ').replace('/', '-')
    return try {
        LocalDate.parse(head)
    } catch (e: DateTimeParseException) {
        null
    }
}
