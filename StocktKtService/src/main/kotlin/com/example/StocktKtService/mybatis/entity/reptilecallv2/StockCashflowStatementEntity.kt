package com.example.StocktKtService.mybatis.entity.reptilecallv2

import java.math.BigDecimal
import java.time.LocalDate

/**
 * 现金流量表 v2 实体，对应表 stock_cashflow_statement_v2。
 *
 * 数据来源：Python `GET /api/v2/stocks/get-cashflow-statement`（tushare **cashflow_vip**），一行 = 一只股票一个报告期的一种报表类型。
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
data class StockCashflowStatementEntity(
    /** 自增主键，insert 时不写 */
    var id: Long? = null,

    /** TS 代码，唯一键的第一列，如 600519.SH */
    var tsCode: String = "",

    /** 公告日期 */
    var annDate: LocalDate? = null,

    /** 实际公告日期 */
    var fAnnDate: LocalDate? = null,

    /** 报告期 */
    var endDate: LocalDate? = null,

    /** 公司类型(1一般工商业2银行3保险4证券7多元金融) */
    var compType: String? = null,

    /** 报表类型：1 合并报表 / 2 单季合并；唯一键第三列，落库为空串而不是 NULL（唯一键里的 NULL 不参与去重） */
    var reportType: String = "",

    /** 报告期类型 */
    var endType: String? = null,

    /** 净利润 */
    var netProfit: BigDecimal? = null,

    /** 财务费用 */
    var finanExp: BigDecimal? = null,

    /** 销售商品、提供劳务收到的现金 */
    var cFrSaleSg: BigDecimal? = null,

    /** 收到的税费返还 */
    var recpTaxRends: BigDecimal? = null,

    /** 客户存款和同业存放款项净增加额 */
    var nDeposIncrFi: BigDecimal? = null,

    /** 向中央银行借款净增加额 */
    var nIncrLoansCb: BigDecimal? = null,

    /** 向其他金融机构拆入资金净增加额 */
    var nIncBorrOthFi: BigDecimal? = null,

    /** 收到原保险合同保费取得的现金 */
    var premFrOrigContr: BigDecimal? = null,

    /** 保户储金净增加额 */
    var nIncrInsuredDep: BigDecimal? = null,

    /** 收到再保业务现金净额 */
    var nReinsurPrem: BigDecimal? = null,

    /** 处置交易性金融资产净增加额 */
    var nIncrDispTfa: BigDecimal? = null,

    /** 收取利息和手续费净增加额 */
    var ifcCashIncr: BigDecimal? = null,

    /** 处置可供出售金融资产净增加额 */
    var nIncrDispFaas: BigDecimal? = null,

    /** 拆入资金净增加额 */
    var nIncrLoansOthBank: BigDecimal? = null,

    /** 回购业务资金净增加额 */
    var nCapIncrRepur: BigDecimal? = null,

    /** 收到其他与经营活动有关的现金 */
    var cFrOthOperateA: BigDecimal? = null,

    /** 经营活动现金流入小计 */
    var cInfFrOperateA: BigDecimal? = null,

    /** 购买商品、接受劳务支付的现金 */
    var cPaidGoodsS: BigDecimal? = null,

    /** 支付给职工以及为职工支付的现金 */
    var cPaidToForEmpl: BigDecimal? = null,

    /** 支付的各项税费 */
    var cPaidForTaxes: BigDecimal? = null,

    /** 客户贷款及垫款净增加额 */
    var nIncrCltLoanAdv: BigDecimal? = null,

    /** 存放央行和同业款项净增加额 */
    var nIncrDepCbob: BigDecimal? = null,

    /** 支付原保险合同赔付款项的现金 */
    var cPayClaimsOrigInco: BigDecimal? = null,

    /** 支付手续费的现金 */
    var payHandlingChrg: BigDecimal? = null,

    /** 支付保单红利的现金 */
    var payCommInsurPlcy: BigDecimal? = null,

    /** 支付其他与经营活动有关的现金 */
    var othCashPayOperAct: BigDecimal? = null,

    /** 经营活动现金流出小计 */
    var stCashOutAct: BigDecimal? = null,

    /** 经营活动产生的现金流量净额 */
    var nCashflowAct: BigDecimal? = null,

    /** 收到其他与投资活动有关的现金 */
    var othRecpRalInvAct: BigDecimal? = null,

    /** 收回投资收到的现金 */
    var cDispWithdrwlInvest: BigDecimal? = null,

    /** 取得投资收益收到的现金 */
    var cRecpReturnInvest: BigDecimal? = null,

    /** 处置固定资产、无形资产和其他长期资产收回的现金净额 */
    var nRecpDispFiolta: BigDecimal? = null,

    /** 处置子公司及其他营业单位收到的现金净额 */
    var nRecpDispSobu: BigDecimal? = null,

    /** 投资活动现金流入小计 */
    var stotInflowsInvAct: BigDecimal? = null,

    /** 购建固定资产、无形资产和其他长期资产支付的现金 */
    var cPayAcqConstFiolta: BigDecimal? = null,

    /** 投资支付的现金 */
    var cPaidInvest: BigDecimal? = null,

    /** 取得子公司及其他营业单位支付的现金净额 */
    var nDispSubsOthBiz: BigDecimal? = null,

    /** 支付其他与投资活动有关的现金 */
    var othPayRalInvAct: BigDecimal? = null,

    /** 质押贷款净增加额 */
    var nIncrPledgeLoan: BigDecimal? = null,

    /** 投资活动现金流出小计 */
    var stotOutInvAct: BigDecimal? = null,

    /** 投资活动产生的现金流量净额 */
    var nCashflowInvAct: BigDecimal? = null,

    /** 取得借款收到的现金 */
    var cRecpBorrow: BigDecimal? = null,

    /** 发行债券收到的现金 */
    var procIssueBonds: BigDecimal? = null,

    /** 收到其他与筹资活动有关的现金 */
    var othCashRecpRalFncAct: BigDecimal? = null,

    /** 筹资活动现金流入小计 */
    var stotCashInFncAct: BigDecimal? = null,

    /** 企业自由现金流量 */
    var freeCashflow: BigDecimal? = null,

    /** 偿还债务支付的现金 */
    var cPrepayAmtBorr: BigDecimal? = null,

    /** 分配股利、利润或偿付利息支付的现金 */
    var cPayDistDpcpIntExp: BigDecimal? = null,

    /** 其中:子公司支付给少数股东的股利、利润 */
    var inclDvdProfitPaidScMs: BigDecimal? = null,

    /** 支付其他与筹资活动有关的现金 */
    var othCashpayRalFncAct: BigDecimal? = null,

    /** 筹资活动现金流出小计 */
    var stotCashoutFncAct: BigDecimal? = null,

    /** 筹资活动产生的现金流量净额 */
    var nCashFlowsFncAct: BigDecimal? = null,

    /** 汇率变动对现金的影响 */
    var effFxFluCash: BigDecimal? = null,

    /** 现金及现金等价物净增加额 */
    var nIncrCashCashEqu: BigDecimal? = null,

    /** 期初现金及现金等价物余额 */
    var cCashEquBegPeriod: BigDecimal? = null,

    /** 期末现金及现金等价物余额 */
    var cCashEquEndPeriod: BigDecimal? = null,

    /** 吸收投资收到的现金 */
    var cRecpCapContrib: BigDecimal? = null,

    /** 其中:子公司吸收少数股东投资收到的现金 */
    var inclCashRecSaims: BigDecimal? = null,

    /** 未确认投资损失 */
    var unconInvestLoss: BigDecimal? = null,

    /** 加:资产减值准备 */
    var provDeprAssets: BigDecimal? = null,

    /** 固定资产折旧、油气资产折耗、生产性生物资产折旧 */
    var deprFaCogaDpba: BigDecimal? = null,

    /** 无形资产摊销 */
    var amortIntangAssets: BigDecimal? = null,

    /** 长期待摊费用摊销 */
    var ltAmortDeferredExp: BigDecimal? = null,

    /** 待摊费用减少 */
    var decrDeferredExp: BigDecimal? = null,

    /** 预提费用增加 */
    var incrAccExp: BigDecimal? = null,

    /** 处置固定、无形资产和其他长期资产的损失 */
    var lossDispFiolta: BigDecimal? = null,

    /** 固定资产报废损失 */
    var lossScrFa: BigDecimal? = null,

    /** 公允价值变动损失 */
    var lossFvChg: BigDecimal? = null,

    /** 投资损失 */
    var investLoss: BigDecimal? = null,

    /** 递延所得税资产减少 */
    var decrDefIncTaxAssets: BigDecimal? = null,

    /** 递延所得税负债增加 */
    var incrDefIncTaxLiab: BigDecimal? = null,

    /** 存货的减少 */
    var decrInventories: BigDecimal? = null,

    /** 经营性应收项目的减少 */
    var decrOperPayable: BigDecimal? = null,

    /** 经营性应付项目的增加 */
    var incrOperPayable: BigDecimal? = null,

    /** 其他 */
    var others: BigDecimal? = null,

    /** 经营活动产生的现金流量净额(间接法) */
    var imNetCashflowOperAct: BigDecimal? = null,

    /** 债务转为资本 */
    var convDebtIntoCap: BigDecimal? = null,

    /** 一年内到期的可转换公司债券 */
    var convCopbondsDueWithin1y: BigDecimal? = null,

    /** 融资租入固定资产 */
    var faFncLeases: BigDecimal? = null,

    /** 现金及现金等价物净增加额(间接法) */
    var imNIncrCashEqu: BigDecimal? = null,

    /** 拆出资金净增加额 */
    var netDismCapitalAdd: BigDecimal? = null,

    /** 代理买卖证券收到的现金净额(元) */
    var netCashReceSec: BigDecimal? = null,

    /** 信用减值损失 */
    var creditImpaLoss: BigDecimal? = null,

    /** 使用权资产折旧 */
    var useRightAssetDep: BigDecimal? = null,

    /** 其他资产减值损失 */
    var othLossAsset: BigDecimal? = null,

    /** 现金的期末余额 */
    var endBalCash: BigDecimal? = null,

    /** 减:现金的期初余额 */
    var begBalCash: BigDecimal? = null,

    /** 加:现金等价物的期末余额 */
    var endBalCashEqu: BigDecimal? = null,

    /** 减:现金等价物的期初余额 */
    var begBalCashEqu: BigDecimal? = null,

    /** 更新标志(1最新） */
    var updateFlag: String? = null
)
