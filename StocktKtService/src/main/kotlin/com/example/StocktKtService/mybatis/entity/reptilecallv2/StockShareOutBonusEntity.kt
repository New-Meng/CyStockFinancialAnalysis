package com.example.StocktKtService.mybatis.entity.reptilecallv2

import java.math.BigDecimal
import java.time.LocalDate

/**
 * 分红送股 v2 实体，对应表 stock_share_out_bonus_v2。
 *
 * 数据来源：Python `GET /api/v2/stocks/get-share-out-bonus`（tushare dividend）。
 *
 * 与 v1 的 [com.example.StocktKtService.mybatis.entity.reptilecall.StockShareOutBonusEntity]
 * 最大的不同是**键的构成**：v1 用 (code, report_period 文本)，v2 用
 * (ts_code, end_date, div_proc)。原因是 tushare 对同一个分红年度会给出多条进度记录：
 *
 *   预披露 → 预案 → 股东大会通过 → 实施
 *
 * 只用 (ts_code, end_date) 做键，后到的记录会把先到的覆盖掉 ——
 * 结果是「实施」可能被上一轮的「预案」冲掉，或者反过来，取决于上游返回顺序。
 * 加上 div_proc 之后，一个分红年度最多留 4 行，正好对应方案的四个阶段。
 *
 * 取最终方案（除权日、每股分红）请筛 divProc = "实施"：
 * 只有这一条记录里 exDate / recordDate / cashDiv 是最终值，预案阶段的 cashDiv 常为 0 或旧值。
 *
 * 所有日期字段都可空：tushare 只在方案走到对应节点时才填。
 * 这种 null 是业务语义（还没到这一步），不是脏数据 —— service 不会因此跳过整行，
 * 只有 endDate（分红年度）缺失才跳过（它是唯一键的一部分，为空无法幂等落库）。
 */
data class StockShareOutBonusEntity(
    /** 自增主键，insert 时不写 */
    var id: Long? = null,

    /** TS 代码，唯一键的第一列，如 600519.SH */
    var tsCode: String = "",

    /** 分红年度（报告期末），唯一键的第二列 */
    var endDate: LocalDate? = null,

    /** 实施进度：预披露 / 预案 / 股东大会通过 / 实施；唯一键的第三列，service 保证非空 */
    var divProc: String = "",

    /** 公告日（预案、决案） */
    var annDate: LocalDate? = null,

    /** 每股送转合计（股） */
    var stkDiv: BigDecimal? = null,

    /** 每股送股比例（股） */
    var stkBoRate: BigDecimal? = null,

    /** 每股转增比例（股） */
    var stkCoRate: BigDecimal? = null,

    /** 每股分红（税后，元） */
    var cashDiv: BigDecimal? = null,

    /** 每股分红（税前，元） */
    var cashDivTax: BigDecimal? = null,

    /** 股权登记日 */
    var recordDate: LocalDate? = null,

    /** 除权除息日 —— 算股息率时的「分红时点」就是这个日期 */
    var exDate: LocalDate? = null,

    /** 派息日 */
    var payDate: LocalDate? = null,

    /** 红股上市日 */
    var divListdate: LocalDate? = null,

    /** 实施公告日 */
    var impAnnDate: LocalDate? = null,

    /** 基准日（tushare 文档标 N，默认不返回） */
    var baseDate: LocalDate? = null,

    /** 基准股本（万股，tushare 文档标 N，默认不返回） */
    var baseShare: BigDecimal? = null
)
