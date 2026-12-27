package com.example.StocktKtService.mybatis.entity.reptilecallv2

import java.math.BigDecimal
import java.time.LocalDate

/**
 * 利润表 v2 实体，对应表 stock_income_statement_v2。
 *
 * 数据来源：Python `GET /api/v2/stocks/get-income-statement`（tushare **income_vip**），一行 = 一只股票一个报告期的一种报表类型。
 *
 * 幂等键 uk_ts_code_end_report = (ts_code, end_date, report_type)：
 * 同一报告期 tushare 会同时给合并报表(report_type=1)与单季合并(report_type=2)，
 * 只用 (ts_code, end_date) 做键会把两种口径互相覆盖。
 * 同步按单只股票拉全历史（不带 report_type 时上游默认只回合并报表 1）。
 *
 * 字段名沿用 tushare 原生英文名（列名与响应报文可逐列对照），
 * Kotlin 属性用驼峰；表头日期 ann_date / f_ann_date / end_date 落库为 DATE，
 * report_type / comp_type / end_type 为字符串编码（如 "1" / "3"），update_flag 原样保留。
 * 数值列一律 DECIMAL(28,6)，单位沿用上游原值（元 / 股），不做换算。
 *
 * 字段用 var + 全默认值：Kotlin 全默认值的 data class 会生成无参构造，
 * MyBatis 才能反射创建实例；刻意不映射 created_at / updated_at（由数据库默认值和 ON UPDATE 维护）。
 */
data class StockIncomeStatementEntity(
    /** 自增主键，insert 时不写 */
    var id: Long? = null,

    /** TS 代码，唯一键的第一列，如 600519.SH */
    var tsCode: String = "",

    /** 公告日期，格式 YYYYMMDD */
    var annDate: LocalDate? = null,

    /** 实际公告日期，格式 YYYYMMDD */
    var fAnnDate: LocalDate? = null,

    /** 报告期，格式 YYYYMMDD */
    var endDate: LocalDate? = null,

    /** 报告类型：1 合并报表（累计）/ 2 单季合并；唯一键第三列，落库为空串而不是 NULL（唯一键里的 NULL 不参与去重） */
    var reportType: String = "",

    /** 公司类型：1 一般工商业 / 2 银行 / 3 保险 / 4 证券 / 7 多元金融 */
    var compType: String? = null,

    /** 报告期类型 */
    var endType: String? = null,

    /** 基本每股收益 */
    var basicEps: BigDecimal? = null,

    /** 稀释每股收益 */
    var dilutedEps: BigDecimal? = null,

    /** 营业总收入 */
    var totalRevenue: BigDecimal? = null,

    /** 营业收入 */
    var revenue: BigDecimal? = null,

    /** 利息收入 */
    var intIncome: BigDecimal? = null,

    /** 已赚保费 */
    var premEarned: BigDecimal? = null,

    /** 手续费及佣金收入 */
    var commIncome: BigDecimal? = null,

    /** 手续费及佣金净收入 */
    var nCommisIncome: BigDecimal? = null,

    /** 其他经营净收益 */
    var nOthIncome: BigDecimal? = null,

    /** 加:其他业务净收益 */
    var nOthBIncome: BigDecimal? = null,

    /** 保险业务收入 */
    var premIncome: BigDecimal? = null,

    /** 减:分出保费 */
    var outPrem: BigDecimal? = null,

    /** 提取未到期责任准备金 */
    var unePremReser: BigDecimal? = null,

    /** 其中:分保费收入 */
    var reinsIncome: BigDecimal? = null,

    /** 代理买卖证券业务净收入 */
    var nSecTbIncome: BigDecimal? = null,

    /** 证券承销业务净收入 */
    var nSecUwIncome: BigDecimal? = null,

    /** 受托客户资产管理业务净收入 */
    var nAssetMgIncome: BigDecimal? = null,

    /** 其他业务收入 */
    var othBIncome: BigDecimal? = null,

    /** 加:公允价值变动净收益 */
    var fvValueChgGain: BigDecimal? = null,

    /** 加:投资净收益 */
    var investIncome: BigDecimal? = null,

    /** 其中:对联营企业和合营企业的投资收益 */
    var assInvestIncome: BigDecimal? = null,

    /** 加:汇兑净收益 */
    var forexGain: BigDecimal? = null,

    /** 营业总成本 */
    var totalCogs: BigDecimal? = null,

    /** 减:营业成本 */
    var operCost: BigDecimal? = null,

    /** 减:利息支出 */
    var intExp: BigDecimal? = null,

    /** 减:手续费及佣金支出 */
    var commExp: BigDecimal? = null,

    /** 减:营业税金及附加 */
    var bizTaxSurchg: BigDecimal? = null,

    /** 减:销售费用 */
    var sellExp: BigDecimal? = null,

    /** 减:管理费用 */
    var adminExp: BigDecimal? = null,

    /** 减:财务费用 */
    var finExp: BigDecimal? = null,

    /** 减:资产减值损失 */
    var assetsImpairLoss: BigDecimal? = null,

    /** 退保金 */
    var premRefund: BigDecimal? = null,

    /** 赔付总支出 */
    var compensPayout: BigDecimal? = null,

    /** 提取保险责任准备金 */
    var reserInsurLiab: BigDecimal? = null,

    /** 保户红利支出 */
    var divPayt: BigDecimal? = null,

    /** 分保费用 */
    var reinsExp: BigDecimal? = null,

    /** 营业支出 */
    var operExp: BigDecimal? = null,

    /** 减:摊回赔付支出 */
    var compensPayoutRefu: BigDecimal? = null,

    /** 减:摊回保险责任准备金 */
    var insurReserRefu: BigDecimal? = null,

    /** 减:摊回分保费用 */
    var reinsCostRefund: BigDecimal? = null,

    /** 其他业务成本 */
    var otherBusCost: BigDecimal? = null,

    /** 营业利润 */
    var operateProfit: BigDecimal? = null,

    /** 加:营业外收入 */
    var nonOperIncome: BigDecimal? = null,

    /** 减:营业外支出 */
    var nonOperExp: BigDecimal? = null,

    /** 其中:减:非流动资产处置净损失 */
    var ncaDisploss: BigDecimal? = null,

    /** 利润总额 */
    var totalProfit: BigDecimal? = null,

    /** 所得税费用 */
    var incomeTax: BigDecimal? = null,

    /** 净利润(含少数股东损益) */
    var nIncome: BigDecimal? = null,

    /** 净利润(不含少数股东损益) */
    var nIncomeAttrP: BigDecimal? = null,

    /** 少数股东损益 */
    var minorityGain: BigDecimal? = null,

    /** 其他综合收益 */
    var othComprIncome: BigDecimal? = null,

    /** 综合收益总额 */
    var tComprIncome: BigDecimal? = null,

    /** 归属于母公司(或股东)的综合收益总额 */
    var comprIncAttrP: BigDecimal? = null,

    /** 归属于少数股东的综合收益总额 */
    var comprIncAttrMS: BigDecimal? = null,

    /** 息税前利润 */
    var ebit: BigDecimal? = null,

    /** 息税折旧摊销前利润 */
    var ebitda: BigDecimal? = null,

    /** 保险业务支出 */
    var insuranceExp: BigDecimal? = null,

    /** 年初未分配利润 */
    var undistProfit: BigDecimal? = null,

    /** 可分配利润 */
    var distableProfit: BigDecimal? = null,

    /** 研发费用 */
    var rdExp: BigDecimal? = null,

    /** 财务费用:利息费用 */
    var finExpIntExp: BigDecimal? = null,

    /** 财务费用:利息收入 */
    var finExpIntInc: BigDecimal? = null,

    /** 盈余公积转入 */
    var transferSurplusRese: BigDecimal? = null,

    /** 住房周转金转入 */
    var transferHousingImprest: BigDecimal? = null,

    /** 其他转入 */
    var transferOth: BigDecimal? = null,

    /** 调整以前年度损益 */
    var adjLossgain: BigDecimal? = null,

    /** 提取法定盈余公积 */
    var withdraLegalSurplus: BigDecimal? = null,

    /** 提取法定公益金 */
    var withdraLegalPubfund: BigDecimal? = null,

    /** 提取企业发展基金 */
    var withdraBizDevfund: BigDecimal? = null,

    /** 提取储备基金 */
    var withdraReseFund: BigDecimal? = null,

    /** 提取任意盈余公积金 */
    var withdraOthErsu: BigDecimal? = null,

    /** 职工奖金福利 */
    var workersWelfare: BigDecimal? = null,

    /** 可供股东分配的利润 */
    var distrProfitShrhder: BigDecimal? = null,

    /** 应付优先股股利 */
    var prfsharePayableDvd: BigDecimal? = null,

    /** 应付普通股股利 */
    var comsharePayableDvd: BigDecimal? = null,

    /** 转作股本的普通股股利 */
    var capitComstockDiv: BigDecimal? = null,

    /** 扣除非经常性损益后的净利润（更正前）（文档标 N，默认不返回） */
    var netAfterNrLpCorrect: BigDecimal? = null,

    /** 信用减值损失（文档标 N，默认不返回） */
    var creditImpaLoss: BigDecimal? = null,

    /** 净敞口套期收益（文档标 N，默认不返回） */
    var netExpoHedgingBenefits: BigDecimal? = null,

    /** 其他资产减值损失（文档标 N，默认不返回） */
    var othImpairLossAssets: BigDecimal? = null,

    /** 营业总成本（二），口径不含信用减值损失及资产减值损失（文档标 N，默认不返回） */
    var totalOpcost: BigDecimal? = null,

    /** 以摊余成本计量的金融资产终止确认收益（文档标 N，默认不返回） */
    var amodcostFinAssets: BigDecimal? = null,

    /** 其他收益（文档标 N，默认不返回） */
    var othIncome: BigDecimal? = null,

    /** 资产处置收益（文档标 N，默认不返回） */
    var assetDispIncome: BigDecimal? = null,

    /** 持续经营净利润（文档标 N，默认不返回） */
    var continuedNetProfit: BigDecimal? = null,

    /** 终止经营净利润（文档标 N，默认不返回） */
    var endNetProfit: BigDecimal? = null,

    /** 更新标识：1 最新，0 修正前 */
    var updateFlag: String? = null
)
