package com.example.StocktKtService.mybatis.entity.reptilecall

import java.math.BigDecimal
import java.time.LocalDate

/**
 * 财务关键指标实体，对应表 stock_financial_indicator。
 *
 * 三方返回的是长表：一行 = 一个报告期 × 一个指标（metric_name）。
 * 幂等键 (code, report_date, metric_name) 刚好对应这条长表的唯一性；
 * 想按报告期透视宽表，用 SQL 按 report_date 分组行转列即可，不必为每个指标建一列
 * ——指标集合会随数据源版本变化，固定列一改就要改表结构。
 *
 * 数值口径：
 * - metricValue 是报告期**累计值**（YTD），singleValue 是**单季值**；
 * - 资产负债率、每股净资产这类时点/存量指标没有单季概念，singleValue 恒为空，属正常；
 * - 单位不统一：金额类指标是元，比率类指标已经是百分数（如 8.75 表示 8.75%），
 *   而 yoy / mom 列是小数（-0.33318888 表示 -33.3%），跨列比较前必须先确认量纲。
 */
data class StockFinancialIndicatorEntity(
    var id: Long? = null,

    /** 股票代码，6 位数字 */
    var code: String = "",

    /** 报告期，来自三方 report_date，如 2025-12-31 */
    var reportDate: LocalDate? = null,

    /** 报告期名称，如 2025年报 */
    var reportName: String? = null,

    /** 报告期序号，如 2025-4（4 表示年报） */
    var reportPeriod: String? = null,

    /** 季度名称，如 2025四季度 */
    var quarterName: String? = null,

    /** 指标英文名（三方原始名），如 parent_holder_net_profit */
    var metricName: String = "",

    /** 报告期累计值 */
    var metricValue: BigDecimal? = null,

    /** 单季值，存量类指标为空 */
    var singleValue: BigDecimal? = null,

    /** 同比增长率，小数 */
    var yoy: BigDecimal? = null,

    /** 环比增长率，小数 */
    var mom: BigDecimal? = null,

    /** 单季同比增长率，小数 */
    var singleYoy: BigDecimal? = null
)
