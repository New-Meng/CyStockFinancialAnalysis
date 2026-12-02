package com.example.StocktKtService.mybatis.entity.reptilecall

import java.time.LocalDate

/**
 * 历史分红明细实体，对应表 stock_share_out_bonus。
 *
 * 幂等键 (code, report_period)。report_period 是文本而不是日期，因为三方这一列混格式：
 * 既有 "2025年报"/"2025三季报"，也有 "2023-11-21"（临时分红按公告日标记）。
 * 按文本做键可以两者都容纳，代价是无法直接用 DB 的日期函数排序 —— 需要排序时
 * 先按 a_share_ex_dividend_date（除权除息日）走，这个字段才是真正的时点。
 *
 * total_bonus / dividend_payout_ratio / pre_tax_dividend_yield 是带单位的原始文本
 * （"7.07亿" / "35.86%" / "1.01%"），刻意存 VARCHAR：拆成数值+单位要额外两列，
 * 而且三方文本格式并不稳定，先如实存原文，需要计算时在查询侧解析。
 */
data class StockShareOutBonusEntity(
    var id: Long? = null,

    /** 股票代码，6 位数字 */
    var code: String = "",

    /** 报告期文本，如 2025年报 / 2023-11-21 */
    var reportPeriod: String = "",

    /** 董事会日期 */
    var boardDate: LocalDate? = null,

    /** 股东大会预案公告日期 */
    var shareholderMeetingNoticeDate: LocalDate? = null,

    /** 实施公告日 */
    var implementationNoticeDate: LocalDate? = null,

    /** 分红方案说明，如 10派20元(含税) */
    var bonusPlan: String? = null,

    /** A 股股权登记日 */
    var aShareRecordDate: LocalDate? = null,

    /** A 股除权除息日 */
    var aShareExDividendDate: LocalDate? = null,

    /** 分红总额，原始文本含单位 */
    var totalBonus: String? = null,

    /** 方案进度：实施方案 / 董事会预案 / 股东大会预案 / 取消分红 */
    var planProgress: String? = null,

    /** 股利支付率，原始文本含 % */
    var dividendPayoutRatio: String? = null,

    /** 税前分红率，原始文本含 % */
    var preTaxDividendYield: String? = null
)
