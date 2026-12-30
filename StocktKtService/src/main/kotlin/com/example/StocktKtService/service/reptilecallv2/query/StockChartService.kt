package com.example.StocktKtService.service.reptilecallv2.query

import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.model.reptilecallv2.query.IndicatorDateType
import com.example.StocktKtService.model.reptilecallv2.query.StockBasicItem
import com.example.StocktKtService.model.reptilecallv2.query.StockChartData
import com.example.StocktKtService.model.reptilecallv2.query.StockDividendPoint
import com.example.StocktKtService.model.reptilecallv2.query.StockIndicatorFields
import com.example.StocktKtService.model.reptilecallv2.query.StockIndicatorPoint
import com.example.StocktKtService.model.reptilecallv2.query.StockPricePoint
import com.example.StocktKtService.model.reptilecallv2.query.StockShareholderPoint
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockCashflowStatementMapper
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockCodeNameMapper
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockFinancialIndicatorMapper
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockIncomeStatementMapper
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockPriceDailyMapper
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockShareOutBonusMapper
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockShareholderTotalMapper
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * 单只股票图表聚合查询（GET /api/v2/reptile/stock/chart）。
 *
 * 一次请求把「基准 + 点缀」四类数据取齐，前端用同一套基准序列直接喂 ECharts：
 *  - priceSeries：stock_price_daily_v2 的每个交易日收盘价（不复权），作为基准 X 轴；
 *  - dividends：stock_share_out_bonus_v2 只取 div_proc='实施'，按除权除息日对齐到最近交易日；
 *    并按分红的报告期末 end_date 关联指标表的 fenhongtotal（分红总额，元）/ fenhonglv（分红率，%）两个衍生列；
 *  - shareholders：stock_shareholder_total_v2，按报告期末筛区间，按 indicatorDateType 对齐；
 *  - indicators：stock_financial_indicator_v2，只查 metrics 指定的列（白名单，最多 20 个）；
 *    其中绝对额 / 衍生字段按 (ts_code, end_date) 关联利润表（report_type='1'）与现金流量表（report_type='1'）实时取值：
 *    n_income_attr_p（归母净利润）、total_revenue（营业总收入）、n_cashflow_act（经营活动现金流净额）、
 *    n_income（净利润）、ocf_to_n_income（净现比 = 经营活动现金流净额 / 净利润）；
 *    holder_num（股东人数）按 (ts_code, end_date) 从股东人数表 stock_shareholder_total_v2 取。
 *
 * 日期统一以 yyyy-MM-dd 字符串出参（项目没配 LocalDate 的 Jackson 序列化，直接吐会被序列化成数组）。
 *
 * 对齐语义（Service 负责算好 alignDate，前端直接按它挂到基准轴上）：
 *  - END 口径：取「不晚于原始日期的最近交易日」（向下取整）；
 *  - ANN 口径：取「不早于公告日的第一个交易日」（向上取整，ann_date 缺失时回退报告期末）；
 *  - 分红固定为除权除息日向下取整；
 *  - 基准区间内找不到可落位交易日（如基准序列为空、日期早于首个/晚于最后一个交易日）时 alignDate=null。
 *
 * 只读接口：不读写 sync_task_v2 等任务表，数据由各自的同步任务负责写入。
 */
@Service
class StockChartService(
    private val stockCodeNameMapper: StockCodeNameMapper,
    private val stockPriceDailyMapper: StockPriceDailyMapper,
    private val stockShareOutBonusMapper: StockShareOutBonusMapper,
    private val stockShareholderTotalMapper: StockShareholderTotalMapper,
    private val stockFinancialIndicatorMapper: StockFinancialIndicatorMapper,
    private val stockIncomeStatementMapper: StockIncomeStatementMapper,
    private val stockCashflowStatementMapper: StockCashflowStatementMapper
) {

    fun chart(
        tsCode: String?,
        startDate: String?,
        endDate: String?,
        metrics: String?,
        indicatorDateType: String?
    ): StockChartData {
        val codeRaw = tsCode?.trim().orEmpty()
        if (codeRaw.isEmpty()) throw BizException.badRequest("股票代码 tsCode 不能为空")

        // 代码归一化：带 '.' 视为 ts_code（后缀转大写），否则按不带后缀的 symbol 精确匹配
        val keyword = codeRaw.uppercase()
        val basicEntity = if (keyword.contains('.')) {
            stockCodeNameMapper.selectByTsCodeOrSymbol(keyword, null)
        } else {
            stockCodeNameMapper.selectByTsCodeOrSymbol(null, keyword)
        } ?: throw BizException.badRequest(
            "未找到股票：$codeRaw，请确认代码正确且股票基础信息已同步（STOCK_BASIC / sync-stock-list）"
        )
        val tsCodeNorm = basicEntity.tsCode

        val end = parseDate(endDate, "endDate") ?: LocalDate.now()
        val start = parseDate(startDate, "startDate") ?: end.minusYears(DEFAULT_YEARS)
        if (start.isAfter(end)) {
            throw BizException.badRequest("startDate（$start）不能晚于 endDate（$end）")
        }

        val dateType = IndicatorDateType.parse(indicatorDateType)
        val metricList = parseMetrics(metrics)

        // 基准序列：按 trade_date 升序，后续对齐依赖有序
        val priceRows = stockPriceDailyMapper.selectRange(tsCodeNorm, start, end)
        val tradeDates = priceRows.mapNotNull { it.tradeDate }
        val priceSeries = priceRows.mapNotNull { e ->
            val tradeDate = e.tradeDate ?: return@mapNotNull null
            StockPricePoint(
                tradeDate = tradeDate.toString(),
                close = e.closePrice,
                turnoverRate = e.turnoverRate,
                turnoverRateF = e.turnoverRateF,
                volumeRatio = e.volumeRatio,
                pe = e.pe,
                peTtm = e.peTtm,
                pb = e.pb,
                ps = e.ps,
                psTtm = e.psTtm,
                dvRatio = e.dvRatio,
                dvTtm = e.dvTtm,
                totalShare = e.totalShare,
                floatShare = e.floatShare,
                freeShare = e.freeShare,
                totalMv = e.totalMv,
                circMv = e.circMv
            )
        }

        // 分红送股：SQL 已固定 div_proc='实施' 并按 COALESCE(ex_date, record_date) 筛区间。
        // 分红率 / 分红总额（fenhonglv / fenhongtotal）是本地衍生指标，存在指标表里、按报告期末对齐，
        // 这里按分红的 end_date 去指标表取（区间取分红 end_date 的最小~最大，避免 ex_date 在窗口早期而报告期在窗口之前时漏取）。
        val bonusRows = stockShareOutBonusMapper.selectImplementedRange(tsCodeNorm, start, end)
        val bonusEndDates = bonusRows.mapNotNull { it.endDate }.distinct().sorted()
        val dividendMetricsByEndDate: Map<String, Map<String, Any?>> = if (bonusEndDates.isEmpty()) {
            emptyMap()
        } else {
            stockFinancialIndicatorMapper.selectIndicatorRows(
                tsCodeNorm,
                bonusEndDates.first(),
                bonusEndDates.last(),
                DIVIDEND_METRIC_COLUMNS
            ).associateBy { it["end_date"] as? String ?: "" }
        }
        val dividends = bonusRows.mapNotNull { e ->
            val rawDate = e.exDate ?: e.recordDate ?: return@mapNotNull null
            val endDateStr = e.endDate?.toString()
            val metricRow = endDateStr?.let { dividendMetricsByEndDate[it] }
            StockDividendPoint(
                endDate = endDateStr.orEmpty(),
                divProc = e.divProc,
                exDate = e.exDate?.toString(),
                recordDate = e.recordDate?.toString(),
                rawDate = rawDate.toString(),
                alignDate = floorTradeDate(tradeDates, rawDate)?.toString(),
                stkDiv = e.stkDiv,
                stkBoRate = e.stkBoRate,
                stkCoRate = e.stkCoRate,
                cashDiv = e.cashDiv,
                cashDivTax = e.cashDivTax,
                fenhongtotal = metricRow?.get("fenhongtotal") as? BigDecimal,
                fenhonglv = metricRow?.get("fenhonglv") as? BigDecimal
            )
        }

        // 股东户数：按报告期末筛区间
        val shareholders = stockShareholderTotalMapper.selectRange(tsCodeNorm, start, end).mapNotNull { e ->
            val endDate = e.endDate ?: return@mapNotNull null
            val rawDate = if (dateType == IndicatorDateType.END) endDate else e.annDate ?: endDate
            StockShareholderPoint(
                endDate = endDate.toString(),
                annDate = e.annDate?.toString(),
                alignDate = alignToTradeDate(tradeDates, rawDate, dateType)?.toString(),
                holderNum = e.holderNum
            )
        }

        // 关键指标 + 报表关联字段：
        // 指标表只查指标列；归母净利润 / 营业总收入 / 净利润从利润表取，经营现金流净额从现金流量表取，
        // 统一按 (ts_code, end_date) 与 report_type='1'（合并报表，累计口径）对齐，再按报告期合并为一个点。
        val indicatorColumns = metricList.filter { it in StockIndicatorFields.ALL }
        val incomeColumns = linkedSetOf<String>()
        if ("n_income_attr_p" in metricList) incomeColumns += "n_income_attr_p"
        if ("total_revenue" in metricList) incomeColumns += "total_revenue"
        if ("n_income" in metricList || "ocf_to_n_income" in metricList) incomeColumns += "n_income"
        val cashflowColumns = linkedSetOf<String>()
        if ("n_cashflow_act" in metricList || "ocf_to_n_income" in metricList) cashflowColumns += "n_cashflow_act"

        val indicatorRows = if (indicatorColumns.isNotEmpty()) {
            stockFinancialIndicatorMapper.selectIndicatorRows(tsCodeNorm, start, end, indicatorColumns)
        } else {
            emptyList()
        }
        val incomeRows = if (incomeColumns.isNotEmpty()) {
            stockIncomeStatementMapper.selectChartFields(tsCodeNorm, start, end, incomeColumns.toList())
        } else {
            emptyList()
        }
        val cashflowRows = if (cashflowColumns.isNotEmpty()) {
            stockCashflowStatementMapper.selectChartFields(tsCodeNorm, start, end, cashflowColumns.toList())
        } else {
            emptyList()
        }

        // 股东人数：指标表没有该列，按报告期末对齐到股东人数表（selectRange 已按 end_date 升序取回）
        val wantHolderNum = "holder_num" in metricList
        val shareholderByEndDate: Map<String, StockShareholderPoint> = if (wantHolderNum) {
            shareholders.associateBy { it.endDate }
        } else {
            emptyMap()
        }

        val indicatorByEndDate = indicatorRows.associateBy { it["end_date"] as? String }
        val incomeByEndDate = incomeRows.associateBy { it["end_date"] as? String }
        val cashflowByEndDate = cashflowRows.associateBy { it["end_date"] as? String }
        // 以指标表报告期为主，并集上报表 / 股东人数表独有的报告期（个别期指标表缺行时绝对值仍可展示）
        val allEndDates = (
            indicatorByEndDate.keys +
                incomeByEndDate.keys +
                cashflowByEndDate.keys +
                shareholderByEndDate.keys
            )
            .filterNotNull()
            .distinct()
            .sorted()

        val indicators = allEndDates.mapNotNull { endDateStr ->
            val indicatorRow = indicatorByEndDate[endDateStr]
            val incomeRow = incomeByEndDate[endDateStr]
            val cashflowRow = cashflowByEndDate[endDateStr]
            val endDate = LocalDate.parse(endDateStr)
            // 公告日优先取指标表，其次利润表、现金流量表（指标表某期缺行时仍有公告日可用于 ANN 口径对齐）
            val annDateStr = (indicatorRow?.get("ann_date") as? String)
                ?: (incomeRow?.get("ann_date") as? String)
                ?: (cashflowRow?.get("ann_date") as? String)
                ?: shareholderByEndDate[endDateStr]?.annDate
            val rawDate = if (dateType == IndicatorDateType.END) {
                endDate
            } else {
                annDateStr?.let { LocalDate.parse(it) } ?: endDate
            }
            StockIndicatorPoint(
                endDate = endDateStr,
                annDate = annDateStr,
                alignDate = alignToTradeDate(tradeDates, rawDate, dateType)?.toString(),
                values = metricList.associateWith { key ->
                    when {
                        key in StockIndicatorFields.ALL -> indicatorRow?.get(key) as? BigDecimal
                        key == "n_income_attr_p" || key == "total_revenue" || key == "n_income" ->
                            incomeRow?.get(key) as? BigDecimal
                        key == "n_cashflow_act" -> cashflowRow?.get(key) as? BigDecimal
                        key == "ocf_to_n_income" -> safeDivide(
                            cashflowRow?.get("n_cashflow_act") as? BigDecimal,
                            incomeRow?.get("n_income") as? BigDecimal
                        )
                        key == "holder_num" -> shareholderByEndDate[endDateStr]?.holderNum
                            ?.let { BigDecimal.valueOf(it) }
                        else -> null
                    }
                }
            )
        }

        return StockChartData(
            basic = StockBasicItem.from(basicEntity),
            startDate = start.toString(),
            endDate = end.toString(),
            indicatorDateType = dateType.name,
            metrics = metricList,
            priceSeries = priceSeries,
            dividends = dividends,
            shareholders = shareholders,
            indicators = indicators
        )
    }

    /**
     * 解析日期入参：支持 yyyy-MM-dd 和 tushare 风格的 yyyyMMdd；空返回 null 由调用方给默认值。
     * 格式非法直接 400，不静默吞掉（否则调用方以为筛了区间，实际查的是默认 3 年）。
     */
    private fun parseDate(raw: String?, field: String): LocalDate? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        val normalized = if (text.length == 8 && text.all { it.isDigit() }) {
            "${text.substring(0, 4)}-${text.substring(4, 6)}-${text.substring(6, 8)}"
        } else {
            text
        }
        return try {
            LocalDate.parse(normalized)
        } catch (e: DateTimeParseException) {
            throw BizException.badRequest("$field 格式应为 yyyy-MM-dd 或 yyyyMMdd：$raw")
        }
    }

    /**
     * 解析 metrics：逗号分隔的指标列名（snake_case），去空、去重、转小写；
     * 不传视为取默认指标；超过上限或含白名单外的名字一律 400（不拼进 SQL）。
     */
    private fun parseMetrics(metrics: String?): List<String> {
        val parsed = metrics
            ?.split(',')
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        if (parsed.isEmpty()) return StockIndicatorFields.DEFAULT_METRICS

        val distinct = parsed.distinct()
        if (distinct.size > MAX_METRICS) {
            throw BizException.badRequest("metrics 最多支持 $MAX_METRICS 个指标，当前 ${distinct.size} 个")
        }
        val invalid = distinct.filterNot { it in StockIndicatorFields.CHART_ALLOWED }
        if (invalid.isNotEmpty()) {
            throw BizException.badRequest(
                "不支持的指标字段：${invalid.joinToString(", ")}；" +
                    "仅接受 stock_financial_indicator_v2 的指标列名（snake_case，如 eps / roe / netprofit_yoy / debt_to_assets），" +
                    "或报表关联/衍生字段（n_income_attr_p / total_revenue / n_cashflow_act / n_income / ocf_to_n_income）" +
                    "或股东人数字段（holder_num）"
            )
        }
        return distinct
    }

    /** 净现比 = 经营活动现金流净额 / 净利润；任一为空或净利润为 0 时返回 null（保留 6 位小数） */
    private fun safeDivide(numerator: BigDecimal?, denominator: BigDecimal?): BigDecimal? {
        if (numerator == null || denominator == null || denominator.compareTo(BigDecimal.ZERO) == 0) {
            return null
        }
        return numerator.divide(denominator, 6, RoundingMode.HALF_UP)
    }

    /** 按 indicatorDateType 把原始日期对齐到基准序列：END 向下取整，ANN 向上取整 */
    private fun alignToTradeDate(tradeDates: List<LocalDate>, rawDate: LocalDate, dateType: IndicatorDateType): LocalDate? =
        when (dateType) {
            IndicatorDateType.END -> floorTradeDate(tradeDates, rawDate)
            IndicatorDateType.ANN -> ceilingTradeDate(tradeDates, rawDate)
        }

    /** 不晚于 rawDate 的最近交易日（向下取整）；早于首个交易日返回 null */
    private fun floorTradeDate(tradeDates: List<LocalDate>, rawDate: LocalDate): LocalDate? {
        if (tradeDates.isEmpty()) return null
        val idx = tradeDates.binarySearch(rawDate)
        return if (idx >= 0) {
            tradeDates[idx]
        } else {
            val insertion = -idx - 1
            if (insertion == 0) null else tradeDates[insertion - 1]
        }
    }

    /** 不早于 rawDate 的第一个交易日（向上取整）；晚于最后一个交易日返回 null */
    private fun ceilingTradeDate(tradeDates: List<LocalDate>, rawDate: LocalDate): LocalDate? {
        if (tradeDates.isEmpty()) return null
        val idx = tradeDates.binarySearch(rawDate)
        return if (idx >= 0) {
            tradeDates[idx]
        } else {
            val insertion = -idx - 1
            if (insertion >= tradeDates.size) null else tradeDates[insertion]
        }
    }

    private companion object {
        /** 不传日期时默认查询最近 3 年 */
        const val DEFAULT_YEARS = 3L

        /** 单次请求最多指定的关键指标数量 */
        const val MAX_METRICS = 20

        /** 分红事件点额外带出的衍生指标列（指标表里按报告期末存，DERIVED_METRIC 任务回填） */
        val DIVIDEND_METRIC_COLUMNS = listOf("fenhongtotal", "fenhonglv")
    }
}
