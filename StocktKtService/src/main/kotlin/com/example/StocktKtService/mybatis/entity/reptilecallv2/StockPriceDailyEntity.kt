package com.example.StocktKtService.mybatis.entity.reptilecallv2

import java.math.BigDecimal
import java.time.LocalDate

/**
 * 每日指标 v2 实体，对应表 stock_price_daily_v2。
 *
 * 数据来源：Python `GET /api/v2/stocks/get-stock-price`（tushare **daily_basic**）。
 *
 * 与 v1 的 [com.example.StocktKtService.mybatis.entity.reptilecall.StockPriceDailyEntity]
 * 的三处差别：
 * 1. 键是 tsCode（600519.SH）而不是 6 位 code —— v2 全程 tushare 口径；
 * 2. 没有 adjust 列 —— daily_basic 只有当日收盘价，不复权也不提供开高低收；
 * 3. 字段名跟 tushare 走，但列的集合是「每日指标」：换手率、量比、PE/PB/PS、股息率、股本市值，
 *    与 v1 腾讯口径的 turnover / volume 没有可复用的部分。
 *
 * Kotlin 侧属性名带语义后缀（closePrice / turnoverRate / totalMv），
 * 落库列名仍是上游原名（见 StockPriceDailyMapper.xml 的列清单），映射关系在 XML 里一一对应。
 *
 * **单位沿用上游，不做换算**：totalShare / floatShare / freeShare 是**万股**，
 * totalMv / circMv 是**万元**，turnoverRate / dvRatio 等是百分数（%）。
 * 要换算成股/元请在使用方处理 —— 入库时保持原值，才能和上游报文逐列对照。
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

    /** 当日收盘价（元）。tushare close */
    var closePrice: BigDecimal? = null,

    /** 换手率（%）：成交量 / 无限售流通股数 */
    var turnoverRate: BigDecimal? = null,

    /** 换手率（%，自由流通股）：成交量 / 自由流通股数 */
    var turnoverRateF: BigDecimal? = null,

    /** 量比（VOL / MA） */
    var volumeRatio: BigDecimal? = null,

    /** 市盈率（总市值 / 净利润），亏损股为 null */
    var pe: BigDecimal? = null,

    /** 市盈率 TTM，亏损股为 null */
    var peTtm: BigDecimal? = null,

    /** 市净率（总市值 / (净资产 - 其他权益工具)） */
    var pb: BigDecimal? = null,

    /** 市销率（总市值 / 营业收入，最新年报） */
    var ps: BigDecimal? = null,

    /** 市销率 TTM */
    var psTtm: BigDecimal? = null,

    /** 股息率（%），除息日发生在去年期间的派现 */
    var dvRatio: BigDecimal? = null,

    /** 股息率 TTM（%），除息日在近 12 个月且分红报告期在 12 个月以内的派现 */
    var dvTtm: BigDecimal? = null,

    /** 总股本（万股） */
    var totalShare: BigDecimal? = null,

    /** 流通股本（万股） */
    var floatShare: BigDecimal? = null,

    /** 自由流通股本（万股） */
    var freeShare: BigDecimal? = null,

    /** 总市值（万元） */
    var totalMv: BigDecimal? = null,

    /** 流通市值（万元） */
    var circMv: BigDecimal? = null
)
