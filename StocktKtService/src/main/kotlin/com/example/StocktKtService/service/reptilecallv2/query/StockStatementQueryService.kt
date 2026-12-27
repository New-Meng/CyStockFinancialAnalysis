package com.example.StocktKtService.service.reptilecallv2.query

import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.model.reptilecallv2.query.StockBasicItem
import com.example.StocktKtService.model.reptilecallv2.query.StockStatementsData
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockBalanceSheetMapper
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockCashflowStatementMapper
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockCodeNameMapper
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockIncomeStatementMapper
import org.springframework.stereotype.Service
import java.sql.Timestamp
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeParseException

/**
 * 单只股票财务三大报表历史查询（GET /api/v2/reptile/stock/statements）。
 *
 * 三张表统一按**报告期末 end_date** 筛 [startDate, endDate] 闭区间：
 * startDate 不传默认 2015-01-01，endDate 不传默认今天；日期支持 yyyy-MM-dd / yyyyMMdd。
 * 股票代码复用图表接口的口径：带 '.' 按 ts_code 精确匹配，不带后缀按 symbol 匹配（大小写不敏感）。
 *
 * 行数据按整行返回（key 为 tushare snake_case 列名），Service 负责：
 *  - 日期列转 yyyy-MM-dd 字符串（项目没配 LocalDate 的 Jackson 序列化，直接吐会变成数组）；
 *  - 剔除内部审计列 id / created_at / updated_at，避免把无关字段暴露给前端。
 *
 * 只读接口：不读写 sync_task_v2 等任务表，数据由对应同步任务 / 单次同步接口写入。
 */
@Service
class StockStatementQueryService(
    private val stockCodeNameMapper: StockCodeNameMapper,
    private val stockIncomeStatementMapper: StockIncomeStatementMapper,
    private val stockBalanceSheetMapper: StockBalanceSheetMapper,
    private val stockCashflowStatementMapper: StockCashflowStatementMapper
) {

    fun statements(tsCode: String?, startDate: String?, endDate: String?): StockStatementsData {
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
        val start = parseDate(startDate, "startDate") ?: DEFAULT_START_DATE
        if (start.isAfter(end)) {
            throw BizException.badRequest("startDate（$start）不能晚于 endDate（$end）")
        }

        return StockStatementsData(
            basic = StockBasicItem.from(basicEntity),
            startDate = start.toString(),
            endDate = end.toString(),
            incomeStatements = normalizeRows(stockIncomeStatementMapper.selectRangeRows(tsCodeNorm, start, end)),
            balanceSheets = normalizeRows(stockBalanceSheetMapper.selectRangeRows(tsCodeNorm, start, end)),
            cashflowStatements = normalizeRows(stockCashflowStatementMapper.selectRangeRows(tsCodeNorm, start, end))
        )
    }

    /** 解析日期入参：支持 yyyy-MM-dd 和 yyyyMMdd；空返回 null 由调用方给默认值，格式非法直接 400 */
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

    /** 剔除内部审计列，并把日期值统一成 yyyy-MM-dd 字符串（保留列顺序，Map 为 LinkedHashMap） */
    private fun normalizeRows(rows: List<Map<String, Any?>>): List<Map<String, Any?>> = rows.map { row ->
        row.entries.asSequence()
            .filter { it.key !in HIDDEN_COLUMNS }
            .associate { it.key to normalizeValue(it.value) }
    }

    private fun normalizeValue(value: Any?): Any? = when (value) {
        is LocalDate -> value.toString()
        is LocalDateTime -> value.toLocalDate().toString()
        is java.sql.Date -> value.toLocalDate().toString()
        is Timestamp -> value.toLocalDateTime().toLocalDate().toString()
        else -> value
    }

    private companion object {
        /** 不传 startDate 时的默认起始日：2015-01-01 */
        val DEFAULT_START_DATE: LocalDate = LocalDate.of(2015, 1, 1)

        /** 不返回给前端的内部审计列 */
        val HIDDEN_COLUMNS: Set<String> = setOf("id", "created_at", "updated_at")
    }
}
