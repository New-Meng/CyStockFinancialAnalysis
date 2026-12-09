package com.example.StocktKtService.mybatis.entity.reptilecallv2

import java.math.BigDecimal
import java.time.LocalDate

/**
 * 日线行情 v2 实体，对应表 stock_price_daily_v2。
 *
 * 数据来源：Python `GET /api/v2/stocks/get-stock-price`（tushare daily，**不复权**）。
 *
 * 与 v1 的 [com.example.StocktKtService.mybatis.entity.reptilecall.StockPriceDailyEntity]
 * 的三处差别：
 * 1. 键是 tsCode（600519.SH）而不是 6 位 code —— v2 全程 tushare 口径；
 * 2. 没有 adjust 列 —— daily 只给不复权价，v1 的 qfq/hfq 三桶在这里不存在；
 * 3. 字段名跟 tushare 走（pre_close / pct_chg / vol / ah_vol…），v1 是腾讯口径
 *    （turnover / volume），两套列集合没有可复用的部分。
 *
 * Kotlin 侧属性名叫 openPrice / priceChange 而不是 open / change：`open` 是修饰符关键字，
 * `change` 又容易和 setter 语义混淆，用带后缀的名字可读性更好；
 * 落库列名仍是上游原名（见 StockPriceDailyMapper.xml 的列清单），映射关系在 XML 里一一对应。
 *
 * 字段用 var + 全默认值：Kotlin 全默认值的 data class 会生成无参构造，
 * MyBatis 才能反射创建实例；纯 val 没有 setter，以后 select 回实体会直接失败。
 *
 * 刻意不映射 created_at / updated_at：两列由数据库默认值和 ON UPDATE 维护。
 */
data class StockPriceDailyEntity(
    /** 自增主键，insert 时不写 */
    var id: Long? = null,

    /** TS 代码，唯一键的一半，如 600519.SH */
    var tsCode: String = "",

    /** 交易日，唯一键的另一半；service 保证非空，解析不出来（YYYYMMDD 不合规）的行会被跳过 */
    var tradeDate: LocalDate? = null,

    /** 开盘价（元） */
    var openPrice: BigDecimal? = null,

    /** 最高价（元） */
    var highPrice: BigDecimal? = null,

    /** 最低价（元） */
    var lowPrice: BigDecimal? = null,

    /** 收盘价（元） */
    var closePrice: BigDecimal? = null,

    /** 昨收价（除权价，元）。tushare pre_close */
    var preClose: BigDecimal? = null,

    /** 涨跌额（元）。tushare 的 `change` 列 */
    var priceChange: BigDecimal? = null,

    /** 涨跌幅（%），基于除权后昨收。tushare pct_chg */
    var pctChg: BigDecimal? = null,

    /** 成交量（手，不含盘后） */
    var vol: BigDecimal? = null,

    /** 成交额（千元，不含盘后） */
    var amount: BigDecimal? = null,

    /** 盘后成交量（手），tushare 默认不返回，通常为 null */
    var ahVol: BigDecimal? = null,

    /** 盘后成交额（千元），tushare 默认不返回，通常为 null */
    var ahAmount: BigDecimal? = null
)
