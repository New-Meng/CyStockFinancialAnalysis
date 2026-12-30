package com.example.StocktKtService.mybatis.entity.reptilecallv2

import java.math.BigDecimal
import java.time.LocalDate

/**
 * 财务关键指标 v2 实体，对应表 stock_financial_indicator_v2。
 *
 * 与 v1 的 [com.example.StocktKtService.mybatis.entity.reptilecall.StockFinancialIndicatorEntity]
 * 是两种表形态：v1 是「报告期 × 指标」的长表，本实体是 tushare fina_indicator 的**宽表**——
 * 一行就是一个报告期，163 个上游指标各一个字段，末尾另有 2 个本地衍生指标（fenhongtotal / fenhonglv）。
 * 上游字段不做裁剪、不做单位换算，落库即上游原值；两个衍生列由衍生指标同步任务写回，
 * 不参与 upsertBatch 的列清单，因此不会被上游同步覆盖。
 *
 * 数值字段一律 BigDecimal?：tushare 返回的 JSON number 可能带多位小数（如 roe_waa=24.64），
 * 用 Double 会引入二进制误差，而列类型是 DECIMAL(28,6)，用 BigDecimal 才对得上。
 *
 * annDate / endDate 用 LocalDate?：接口给的是 "YYYYMMDD" 字符串，由 service 转换；
 * endDate 是唯一键的一部分，落库前必须非空（为空的行直接跳过）。
 *
 * 字段用 var + 全默认值：Kotlin 全默认值的 data class 会生成无参构造，
 * MyBatis 才能反射创建实例；纯 val 没有 setter，以后 select 回实体会直接失败。
 *
 * 刻意不映射 created_at / updated_at：两列由数据库默认值和 ON UPDATE 维护。
 */
data class StockFinancialIndicatorEntity(
    /** 自增主键，insert 时不写 */
    var id: Long? = null,

    /** TS 代码，唯一键，如 600519.SH */
    var tsCode: String = "",

    /** 公告日期，tushare YYYYMMDD 转换而来，可能为空 */
    var annDate: LocalDate? = null,

    /** 报告期，tushare YYYYMMDD 转换而来，唯一键 */
    var endDate: LocalDate? = null,

    /** 基本每股收益。 */
    var eps: BigDecimal? = null,

    /** 稀释每股收益。 */
    var dtEps: BigDecimal? = null,

    /** 每股营业总收入。 */
    var totalRevenuePs: BigDecimal? = null,

    /** 每股营业收入。 */
    var revenuePs: BigDecimal? = null,

    /** 每股资本公积。 */
    var capitalResePs: BigDecimal? = null,

    /** 每股盈余公积。 */
    var surplusResePs: BigDecimal? = null,

    /** 每股未分配利润。 */
    var undistProfitPs: BigDecimal? = null,

    /** 每股净资产。 */
    var bps: BigDecimal? = null,

    /** 每股经营活动产生的现金流量净额。 */
    var ocfps: BigDecimal? = null,

    /** 每股留存收益。 */
    var retainedps: BigDecimal? = null,

    /** 每股现金流量净额。 */
    var cfps: BigDecimal? = null,

    /** 每股息税前利润。 */
    var ebitPs: BigDecimal? = null,

    /** 每股企业自由现金流量。 */
    var fcffPs: BigDecimal? = null,

    /** 每股股东自由现金流量。 */
    var fcfePs: BigDecimal? = null,

    /** 期末摊薄每股收益。 */
    var diluted2Eps: BigDecimal? = null,

    /** 非经常性损益。 */
    var extraItem: BigDecimal? = null,

    /** 扣除非经常性损益后的净利润。 */
    var profitDedt: BigDecimal? = null,

    /** 毛利。 */
    var grossMargin: BigDecimal? = null,

    /** 流动比率。 */
    var currentRatio: BigDecimal? = null,

    /** 速动比率。 */
    var quickRatio: BigDecimal? = null,

    /** 保守速动比率。 */
    var cashRatio: BigDecimal? = null,

    /** 净债务。 */
    var netdebt: BigDecimal? = null,

    /** 带息债务。 */
    var interestdebt: BigDecimal? = null,

    /** 无息流动负债。 */
    var currentExint: BigDecimal? = null,

    /** 无息非流动负债。 */
    var noncurrentExint: BigDecimal? = null,

    /** 有形资产。 */
    var tangibleAsset: BigDecimal? = null,

    /** 营运资金。 */
    var workingCapital: BigDecimal? = null,

    /** 营运流动资本。 */
    var networkingCapital: BigDecimal? = null,

    /** 全部投入资本。 */
    var investCapital: BigDecimal? = null,

    /** 留存收益。 */
    var retainedEarnings: BigDecimal? = null,

    /** 资产负债率。 */
    var debtToAssets: BigDecimal? = null,

    /** 权益乘数。 */
    var assetsToEqt: BigDecimal? = null,

    /** 权益乘数（杜邦分析）。 */
    var dpAssetsToEqt: BigDecimal? = null,

    /** 流动负债/负债合计。 */
    var currentdebtToDebt: BigDecimal? = null,

    /** 非流动负债/负债合计。 */
    var longdebToDebt: BigDecimal? = null,

    /** 产权比率。 */
    var debtToEqt: BigDecimal? = null,

    /** 归属于母公司的股东权益/负债合计。 */
    var eqtToDebt: BigDecimal? = null,

    /** 归属于母公司的股东权益/带息债务。 */
    var eqtToInterestdebt: BigDecimal? = null,

    /** 归属于母公司的股东权益/全部投入资本。 */
    var eqtToTalcapital: BigDecimal? = null,

    /** 带息债务/全部投入资本。 */
    var intToTalcap: BigDecimal? = null,

    /** 有形资产/负债合计。 */
    var tangibleassetToDebt: BigDecimal? = null,

    /** 有形资产/带息债务。 */
    var tangassetToIntdebt: BigDecimal? = null,

    /** 有形资产/净债务。 */
    var tangibleassetToNetdebt: BigDecimal? = null,

    /** 有形资产/总资产。 */
    var tbassetsToTotalassets: BigDecimal? = null,

    /** 经营活动现金流量净额/负债合计。 */
    var ocfToDebt: BigDecimal? = null,

    /** 经营活动现金流量净额/流动负债。 */
    var ocfToShortdebt: BigDecimal? = null,

    /** 经营活动现金流量净额/带息债务。 */
    var ocfToInterestdebt: BigDecimal? = null,

    /** 经营活动现金流量净额/净债务。 */
    var ocfToNetdebt: BigDecimal? = null,

    /** 已获利息倍数（EBIT/利息费用）。 */
    var ebitToInterest: BigDecimal? = null,

    /** 长期债务与营运资金比率。 */
    var longdebtToWorkingcapital: BigDecimal? = null,

    /** 息税折旧摊销前利润/负债合计。 */
    var ebitdaToDebt: BigDecimal? = null,

    /** 货币资金/流动负债。 */
    var cashToLiqdebt: BigDecimal? = null,

    /** 货币资金/带息流动负债。 */
    var cashToLiqdebtWithinterest: BigDecimal? = null,

    /** 营业利润/流动负债。 */
    var opToLiqdebt: BigDecimal? = null,

    /** 营业利润/负债合计。 */
    var opToDebt: BigDecimal? = null,

    /** 存货周转率。 */
    var invTurn: BigDecimal? = null,

    /** 存货周转天数。 */
    var invturnDays: BigDecimal? = null,

    /** 应收账款周转率。 */
    var arTurn: BigDecimal? = null,

    /** 应收账款周转天数。 */
    var arturnDays: BigDecimal? = null,

    /** 流动资产周转率。 */
    var caTurn: BigDecimal? = null,

    /** 固定资产周转率。 */
    var faTurn: BigDecimal? = null,

    /** 固定资产合计周转率。 */
    var totalFaTrun: BigDecimal? = null,

    /** 总资产周转率。 */
    var assetsTurn: BigDecimal? = null,

    /** 营业周期。 */
    var turnDays: BigDecimal? = null,

    /** 经营活动净收益。 */
    var opIncome: BigDecimal? = null,

    /** 价值变动净收益。 */
    var valuechangeIncome: BigDecimal? = null,

    /** 利息费用。 */
    var interstIncome: BigDecimal? = null,

    /** 折旧与摊销。 */
    var daa: BigDecimal? = null,

    /** 息税前利润。 */
    var ebit: BigDecimal? = null,

    /** 息税折旧摊销前利润。 */
    var ebitda: BigDecimal? = null,

    /** 企业自由现金流量。 */
    var fcff: BigDecimal? = null,

    /** 股权自由现金流量。 */
    var fcfe: BigDecimal? = null,

    /** 固定资产合计。 */
    var fixedAssets: BigDecimal? = null,

    /** 研发投入合计。 */
    var rdExp: BigDecimal? = null,

    /** 销售净利率。 */
    var netprofitMargin: BigDecimal? = null,

    /** 销售毛利率。 */
    var grossprofitMargin: BigDecimal? = null,

    /** 销售成本率。 */
    var cogsOfSales: BigDecimal? = null,

    /** 销售期间费用率。 */
    var expenseOfSales: BigDecimal? = null,

    /** 净利润/营业总收入。 */
    var profitToGr: BigDecimal? = null,

    /** 销售费用/营业总收入。 */
    var saleexpToGr: BigDecimal? = null,

    /** 管理费用/营业总收入。 */
    var adminexpOfGr: BigDecimal? = null,

    /** 财务费用/营业总收入。 */
    var finaexpOfGr: BigDecimal? = null,

    /** 资产减值损失/营业总收入。 */
    var impaiTtm: BigDecimal? = null,

    /** 营业总成本/营业总收入。 */
    var gcOfGr: BigDecimal? = null,

    /** 营业利润/营业总收入。 */
    var opOfGr: BigDecimal? = null,

    /** 息税前利润/营业总收入。 */
    var ebitOfGr: BigDecimal? = null,

    /** 利润总额/营业收入。 */
    var profitToOp: BigDecimal? = null,

    /** 扣除财务费用前营业利润。 */
    var profitPrefinExp: BigDecimal? = null,

    /** 非营业利润。 */
    var nonOpProfit: BigDecimal? = null,

    /** 营业利润/利润总额。 */
    var opToEbt: BigDecimal? = null,

    /** 非营业利润/利润总额。 */
    var nopToEbt: BigDecimal? = null,

    /** 经营活动现金流量净额/营业利润。 */
    var ocfToProfit: BigDecimal? = null,

    /** 经营活动净收益/利润总额。 */
    var opincomeOfEbt: BigDecimal? = null,

    /** 价值变动净收益/利润总额。 */
    var investincomeOfEbt: BigDecimal? = null,

    /** 营业外收支净额/利润总额。 */
    var nOpProfitOfEbt: BigDecimal? = null,

    /** 所得税/利润总额。 */
    var taxToEbt: BigDecimal? = null,

    /** 扣除非经常性损益后的净利润/净利润。 */
    var dtprofitToProfit: BigDecimal? = null,

    /** 销售商品提供劳务收到的现金/营业收入。 */
    var salescashToOr: BigDecimal? = null,

    /** 经营活动现金流量净额/营业收入。 */
    var ocfToOr: BigDecimal? = null,

    /** 经营活动现金流量净额/经营活动净收益。 */
    var ocfToOpincome: BigDecimal? = null,

    /** 资本支出/折旧和摊销。 */
    var capitalizedToDa: BigDecimal? = null,

    /** 净资产收益率。 */
    var roe: BigDecimal? = null,

    /** 加权平均净资产收益率。 */
    var roeWaa: BigDecimal? = null,

    /** 扣除非经常性损益后的净资产收益率。 */
    var roeDt: BigDecimal? = null,

    /** 总资产报酬率。 */
    var roa: BigDecimal? = null,

    /** 总资产净利润。 */
    var npta: BigDecimal? = null,

    /** 投入资本回报率。 */
    var roic: BigDecimal? = null,

    /** 年化净资产收益率。 */
    var roeYearly: BigDecimal? = null,

    /** 年化总资产报酬率。 */
    var roa2Yearly: BigDecimal? = null,

    /** 年化总资产净利率。 */
    var roaYearly: BigDecimal? = null,

    /** 总资产净利率（杜邦分析）。 */
    var roaDp: BigDecimal? = null,

    /** 年化投入资本回报率。 */
    var roicYearly: BigDecimal? = null,

    /** 平均净资产收益率（增发条件）。 */
    var roeAvg: BigDecimal? = null,

    /** 流动资产/总资产。 */
    var caToAssets: BigDecimal? = null,

    /** 非流动资产/总资产。 */
    var ncaToAssets: BigDecimal? = null,

    /** 经营活动单季度净收益。 */
    var qOpincome: BigDecimal? = null,

    /** 价值变动单季度净收益。 */
    var qInvestincome: BigDecimal? = null,

    /** 扣非后单季度净利润。 */
    var qDtprofit: BigDecimal? = null,

    /** 每股收益（单季度）。 */
    var qEps: BigDecimal? = null,

    /** 销售净利率（单季度）。 */
    var qNetprofitMargin: BigDecimal? = null,

    /** 销售毛利率（单季度）。 */
    var qGsprofitMargin: BigDecimal? = null,

    /** 销售期间费用率（单季度）。 */
    var qExpToSales: BigDecimal? = null,

    /** 净利润/营业总收入（单季度）。 */
    var qProfitToGr: BigDecimal? = null,

    /** 销售费用/营业总收入（单季度）。 */
    var qSaleexpToGr: BigDecimal? = null,

    /** 管理费用/营业总收入（单季度）。 */
    var qAdminexpToGr: BigDecimal? = null,

    /** 财务费用/营业总收入（单季度）。 */
    var qFinaexpToGr: BigDecimal? = null,

    /** 资产减值损失/营业总收入（单季度）。 */
    var qImpairToGrTtm: BigDecimal? = null,

    /** 营业总成本/营业总收入（单季度）。 */
    var qGcToGr: BigDecimal? = null,

    /** 营业利润/营业总收入（单季度）。 */
    var qOpToGr: BigDecimal? = null,

    /** 净资产收益率（单季度）。 */
    var qRoe: BigDecimal? = null,

    /** 扣非净资产收益率（单季度）。 */
    var qDtRoe: BigDecimal? = null,

    /** 总资产净利润（单季度）。 */
    var qNpta: BigDecimal? = null,

    /** 经营活动净收益/利润总额（单季度）。 */
    var qOpincomeToEbt: BigDecimal? = null,

    /** 价值变动净收益/利润总额（单季度）。 */
    var qInvestincomeToEbt: BigDecimal? = null,

    /** 扣非净利润/净利润（单季度）。 */
    var qDtprofitToProfit: BigDecimal? = null,

    /** 销售商品提供劳务收到的现金/营业收入（单季度）。 */
    var qSalescashToOr: BigDecimal? = null,

    /** 经营现金流/营业收入（单季度）。 */
    var qOcfToSales: BigDecimal? = null,

    /** 经营现金流/经营活动净收益（单季度）。 */
    var qOcfToOr: BigDecimal? = null,

    /** 基本每股收益同比增长率（%）。 */
    var basicEpsYoy: BigDecimal? = null,

    /** 稀释每股收益同比增长率（%）。 */
    var dtEpsYoy: BigDecimal? = null,

    /** 每股经营现金流同比增长率（%）。 */
    var cfpsYoy: BigDecimal? = null,

    /** 营业利润同比增长率（%）。 */
    var opYoy: BigDecimal? = null,

    /** 利润总额同比增长率（%）。 */
    var ebtYoy: BigDecimal? = null,

    /** 归母净利润同比增长率（%）。 */
    var netprofitYoy: BigDecimal? = null,

    /** 扣非归母净利润同比增长率（%）。 */
    var dtNetprofitYoy: BigDecimal? = null,

    /** 经营现金流同比增长率（%）。 */
    var ocfYoy: BigDecimal? = null,

    /** 净资产收益率（摊薄）同比增长率（%）。 */
    var roeYoy: BigDecimal? = null,

    /** 每股净资产相对年初增长率（%）。 */
    var bpsYoy: BigDecimal? = null,

    /** 资产总计相对年初增长率（%）。 */
    var assetsYoy: BigDecimal? = null,

    /** 归母股东权益相对年初增长率（%）。 */
    var eqtYoy: BigDecimal? = null,

    /** 营业总收入同比增长率（%）。 */
    var trYoy: BigDecimal? = null,

    /** 营业收入同比增长率（%）。 */
    var orYoy: BigDecimal? = null,

    /** 净资产同比增长率（%）。 */
    var equityYoy: BigDecimal? = null,

    /** 营业总收入同比增长率（%，单季度）。 */
    var qGrYoy: BigDecimal? = null,

    /** 营业总收入环比增长率（%，单季度）。 */
    var qGrQoq: BigDecimal? = null,

    /** 营业收入同比增长率（%，单季度）。 */
    var qSalesYoy: BigDecimal? = null,

    /** 营业收入环比增长率（%，单季度）。 */
    var qSalesQoq: BigDecimal? = null,

    /** 营业利润同比增长率（%，单季度）。 */
    var qOpYoy: BigDecimal? = null,

    /** 营业利润环比增长率（%，单季度）。 */
    var qOpQoq: BigDecimal? = null,

    /** 净利润同比增长率（%，单季度）。 */
    var qProfitYoy: BigDecimal? = null,

    /** 净利润环比增长率（%，单季度）。 */
    var qProfitQoq: BigDecimal? = null,

    /** 归母净利润同比增长率（%，单季度）。 */
    var qNetprofitYoy: BigDecimal? = null,

    /** 归母净利润环比增长率（%，单季度）。 */
    var qNetprofitQoq: BigDecimal? = null,

    /** 现金分红总额（元，税前）：每股派现 × 股权登记日前最近交易日总股本；本地衍生指标。 */
    var fenhongtotal: BigDecimal? = null,

    /** 分红率（%）：现金分红总额 / 同期归母净利润 × 100；净利润 ≤ 0 或未分红为 NULL。 */
    var fenhonglv: BigDecimal? = null,

    /** 更新标识 */
    var updateFlag: String? = null
)
