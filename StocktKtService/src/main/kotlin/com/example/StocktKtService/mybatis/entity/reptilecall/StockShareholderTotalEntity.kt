package com.example.StocktKtService.mybatis.entity.reptilecall

import java.math.BigDecimal
import java.time.LocalDate

/**
 * 股东户数明细实体，对应表 stock_shareholder_total。
 *
 * 与 stock_code_name 同一套约定：var + 全默认值，MyBatis 才能反射造对象；
 * created_at / updated_at 由数据库维护，应用侧不写。
 *
 * 幂等键是 (code, end_date)：同一只股票同一个统计截止日只有一条，
 * 上游重复返回时走 ON DUPLICATE KEY UPDATE 覆盖，不会堆重复行。
 */
data class StockShareholderTotalEntity(
    var id: Long? = null,

    /** 股票代码，6 位数字 */
    var code: String = "",

    /** 股东户数统计截止日，来自三方 end_date，是幂等键的一部分，不能为空 */
    var endDate: LocalDate? = null,

    /** 股票名称，来自三方 name（同一只股票各期相同，冗余存一份便于直接查表看数） */
    var name: String = "",

    /** 区间涨跌幅（%） */
    var intervalChangeRate: BigDecimal? = null,

    /** 本次股东户数 */
    var holderNum: Long? = null,

    /** 上次股东户数 */
    var prevHolderNum: Long? = null,

    /** 股东户数增减（绝对数） */
    var holderNumChange: Long? = null,

    /** 股东户数增减比例（%） */
    var holderNumRatio: BigDecimal? = null,

    /** 户均持股市值（元） */
    var avgMarketCap: BigDecimal? = null,

    /** 户均持股数量（股） */
    var avgHoldNum: BigDecimal? = null,

    /** 总市值（元） */
    var totalMarketCap: BigDecimal? = null,

    /** 总股本（股） */
    var totalShares: BigDecimal? = null,

    /** 股本变动 */
    var shareChange: Long? = null,

    /** 股本变动原因 */
    var changeReason: String? = null,

    /** 股东户数公告日期 */
    var noticeDate: LocalDate? = null
)
