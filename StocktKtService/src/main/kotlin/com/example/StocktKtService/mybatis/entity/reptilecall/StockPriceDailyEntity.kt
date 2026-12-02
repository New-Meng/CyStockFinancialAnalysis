package com.example.StocktKtService.mybatis.entity.reptilecall

import java.math.BigDecimal
import java.time.LocalDate

/**
 * 日线行情实体，对应表 stock_price_daily。
 *
 * 幂等键是 (code, trade_date, adjust)：复权方式必须进键。
 * 不复权、前复权、后复权是同一交易日的三套价格，只按 (code, trade_date) 做键会互相覆盖，
 * 历史序列算出来就是错的。
 *
 * adjust 说明（与三方一致）：
 * - ""   不复权，时点指标（股息率、PB）必须用这一套；
 * - qfq  前复权，腾讯接口是减法式复权，早年数据可能出现负价格，落库不做修正，只在日志里告警；
 * - hfq  后复权。
 */
data class StockPriceDailyEntity(
    var id: Long? = null,

    /** 股票代码，6 位数字 */
    var code: String = "",

    /** 交易日，来自三方 date */
    var tradeDate: LocalDate? = null,

    /** 复权方式：'' / qfq / hfq */
    var adjust: String = "",

    /** 开盘价 */
    var openPrice: BigDecimal? = null,

    /** 收盘价 */
    var closePrice: BigDecimal? = null,

    /** 最高价 */
    var highPrice: BigDecimal? = null,

    /** 最低价 */
    var lowPrice: BigDecimal? = null,

    /** 成交量（手） */
    var volume: BigDecimal? = null,

    /** 换手率，小数形式（0.0123 = 1.23%），不是百分数 */
    var turnover: BigDecimal? = null,

    /** 成交额（元） */
    var amount: BigDecimal? = null
)
