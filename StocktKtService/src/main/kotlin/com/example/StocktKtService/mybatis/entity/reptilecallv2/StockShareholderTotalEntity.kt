package com.example.StocktKtService.mybatis.entity.reptilecallv2

import java.time.LocalDate

/**
 * 历史股东户数 v2 实体，对应表 stock_shareholder_total_v2。
 *
 * 数据来源：Python `GET /api/v2/stocks/get-shareholder-total`（tushare stk_holdernumber）。
 *
 * 只有 4 个业务字段，比 v1 的
 * [com.example.StocktKtService.mybatis.entity.reptilecall.StockShareholderTotalEntity]
 * （13 个字段：区间涨跌幅、户均持股市值、总股本、变动原因…）少得多。
 * 不是漏了：v1 那套是东财汇总后的衍生值，tushare 这个接口只给原始户数，
 * 户均市值这类指标要拿它和 stock_price_daily_v2 / 股本表自己算，算出来也不该回填到这张原始表里。
 *
 * endDate 是**截止日期（报告期末）**，annDate 是**公告日期**：
 * 幂等键用 endDate —— 同一只股票同一个报告期末只有一条户数，
 * 而公告日可能因更正而变（变了就覆盖，不新增一行）。
 *
 * holderNum 允许为空：tushare 偶发给空值。置 0 会把「未知」变成「零股东」，
 * 这种错误一旦入库，任何均值/环比计算都会被带偏，所以宁可留 null。
 */
data class StockShareholderTotalEntity(
    /** 自增主键，insert 时不写 */
    var id: Long? = null,

    /** TS 代码，唯一键的一半，如 600519.SH */
    var tsCode: String = "",

    /** 截止日期（报告期末），唯一键的另一半 */
    var endDate: LocalDate? = null,

    /** 公告日期，可空 */
    var annDate: LocalDate? = null,

    /** 股东户数，可空 */
    var holderNum: Long? = null
)
