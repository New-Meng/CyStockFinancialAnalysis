package com.example.StocktKtService.mybatis.entity.reptilecallv2

import java.math.BigDecimal
import java.time.LocalDate

/**
 * 资产负债表 v2 实体，对应表 stock_balance_sheet_v2。
 *
 * 数据来源：Python `GET /api/v2/stocks/get-balance-sheet`（tushare **balancesheet_vip**），一行 = 一只股票一个报告期的一种报表类型。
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
data class StockBalanceSheetEntity(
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

    /** 报表类型：1 合并报表 / 2 单季合并；唯一键第三列，落库为空串而不是 NULL（唯一键里的 NULL 不参与去重） */
    var reportType: String = "",

    /** 公司类型（1一般工商业2银行3保险4证券7多元金融） */
    var compType: String? = null,

    /** 报告期类型 */
    var endType: String? = null,

    /** 期末总股本（股） */
    var totalShare: BigDecimal? = null,

    /** 资本公积金 */
    var capRese: BigDecimal? = null,

    /** 未分配利润 */
    var undistrPorfit: BigDecimal? = null,

    /** 盈余公积金 */
    var surplusRese: BigDecimal? = null,

    /** 专项储备 */
    var specialRese: BigDecimal? = null,

    /** 货币资金 */
    var moneyCap: BigDecimal? = null,

    /** 交易性金融资产 */
    var tradAsset: BigDecimal? = null,

    /** 应收票据 */
    var notesReceiv: BigDecimal? = null,

    /** 应收账款 */
    var accountsReceiv: BigDecimal? = null,

    /** 其他应收款 */
    var othReceiv: BigDecimal? = null,

    /** 预付款项 */
    var prepayment: BigDecimal? = null,

    /** 应收股利 */
    var divReceiv: BigDecimal? = null,

    /** 应收利息 */
    var intReceiv: BigDecimal? = null,

    /** 存货 */
    var inventories: BigDecimal? = null,

    /** 待摊费用 */
    var amorExp: BigDecimal? = null,

    /** 一年内到期的非流动资产 */
    var ncaWithin1y: BigDecimal? = null,

    /** 结算备付金 */
    var settRsrv: BigDecimal? = null,

    /** 拆出资金 */
    var loantoOthBankFi: BigDecimal? = null,

    /** 应收保费 */
    var premiumReceiv: BigDecimal? = null,

    /** 应收分保账款 */
    var reinsurReceiv: BigDecimal? = null,

    /** 应收分保合同准备金 */
    var reinsurResReceiv: BigDecimal? = null,

    /** 买入返售金融资产 */
    var purResaleFa: BigDecimal? = null,

    /** 其他流动资产 */
    var othCurAssets: BigDecimal? = null,

    /** 流动资产合计 */
    var totalCurAssets: BigDecimal? = null,

    /** 可供出售金融资产 */
    var faAvailForSale: BigDecimal? = null,

    /** 持有至到期投资 */
    var htmInvest: BigDecimal? = null,

    /** 长期股权投资 */
    var ltEqtInvest: BigDecimal? = null,

    /** 投资性房地产 */
    var investRealEstate: BigDecimal? = null,

    /** 定期存款 */
    var timeDeposits: BigDecimal? = null,

    /** 其他资产 */
    var othAssets: BigDecimal? = null,

    /** 长期应收款 */
    var ltRec: BigDecimal? = null,

    /** 固定资产 */
    var fixAssets: BigDecimal? = null,

    /** 在建工程 */
    var cip: BigDecimal? = null,

    /** 工程物资 */
    var constMaterials: BigDecimal? = null,

    /** 固定资产清理 */
    var fixedAssetsDisp: BigDecimal? = null,

    /** 生产性生物资产 */
    var producBioAssets: BigDecimal? = null,

    /** 油气资产 */
    var oilAndGasAssets: BigDecimal? = null,

    /** 无形资产 */
    var intanAssets: BigDecimal? = null,

    /** 研发支出 */
    var rAndD: BigDecimal? = null,

    /** 商誉 */
    var goodwill: BigDecimal? = null,

    /** 长期待摊费用 */
    var ltAmorExp: BigDecimal? = null,

    /** 递延所得税资产 */
    var deferTaxAssets: BigDecimal? = null,

    /** 发放贷款及垫款 */
    var decrInDisbur: BigDecimal? = null,

    /** 其他非流动资产 */
    var othNca: BigDecimal? = null,

    /** 非流动资产合计 */
    var totalNca: BigDecimal? = null,

    /** 现金及存放中央银行款项 */
    var cashReserCb: BigDecimal? = null,

    /** 存放同业和其它金融机构款项 */
    var deposInOthBfi: BigDecimal? = null,

    /** 贵金属 */
    var precMetals: BigDecimal? = null,

    /** 衍生金融资产 */
    var derivAssets: BigDecimal? = null,

    /** 应收分保未到期责任准备金 */
    var rrReinsUnePrem: BigDecimal? = null,

    /** 应收分保未决赔款准备金 */
    var rrReinsOutstdCla: BigDecimal? = null,

    /** 应收分保寿险责任准备金 */
    var rrReinsLinsLiab: BigDecimal? = null,

    /** 应收分保长期健康险责任准备金 */
    var rrReinsLthinsLiab: BigDecimal? = null,

    /** 存出保证金 */
    var refundDepos: BigDecimal? = null,

    /** 保户质押贷款 */
    var phPledgeLoans: BigDecimal? = null,

    /** 存出资本保证金 */
    var refundCapDepos: BigDecimal? = null,

    /** 独立账户资产 */
    var indepAcctAssets: BigDecimal? = null,

    /** 其中：客户资金存款 */
    var clientDepos: BigDecimal? = null,

    /** 其中：客户备付金 */
    var clientProv: BigDecimal? = null,

    /** 其中:交易席位费 */
    var transacSeatFee: BigDecimal? = null,

    /** 应收款项类投资 */
    var investAsReceiv: BigDecimal? = null,

    /** 资产总计 */
    var totalAssets: BigDecimal? = null,

    /** 长期借款 */
    var ltBorr: BigDecimal? = null,

    /** 短期借款 */
    var stBorr: BigDecimal? = null,

    /** 向中央银行借款 */
    var cbBorr: BigDecimal? = null,

    /** 吸收存款及同业存放 */
    var deposIbDeposits: BigDecimal? = null,

    /** 拆入资金 */
    var loanOthBank: BigDecimal? = null,

    /** 交易性金融负债 */
    var tradingFl: BigDecimal? = null,

    /** 应付票据 */
    var notesPayable: BigDecimal? = null,

    /** 应付账款 */
    var acctPayable: BigDecimal? = null,

    /** 预收款项 */
    var advReceipts: BigDecimal? = null,

    /** 卖出回购金融资产款 */
    var soldForRepurFa: BigDecimal? = null,

    /** 应付手续费及佣金 */
    var commPayable: BigDecimal? = null,

    /** 应付职工薪酬 */
    var payrollPayable: BigDecimal? = null,

    /** 应交税费 */
    var taxesPayable: BigDecimal? = null,

    /** 应付利息 */
    var intPayable: BigDecimal? = null,

    /** 应付股利 */
    var divPayable: BigDecimal? = null,

    /** 其他应付款 */
    var othPayable: BigDecimal? = null,

    /** 预提费用 */
    var accExp: BigDecimal? = null,

    /** 递延收益 */
    var deferredInc: BigDecimal? = null,

    /** 应付短期债券 */
    var stBondsPayable: BigDecimal? = null,

    /** 应付分保账款 */
    var payableToReinsurer: BigDecimal? = null,

    /** 保险合同准备金 */
    var rsrvInsurCont: BigDecimal? = null,

    /** 代理买卖证券款 */
    var actingTradingSec: BigDecimal? = null,

    /** 代理承销证券款 */
    var actingUwSec: BigDecimal? = null,

    /** 一年内到期的非流动负债 */
    var nonCurLiabDue1y: BigDecimal? = null,

    /** 其他流动负债 */
    var othCurLiab: BigDecimal? = null,

    /** 流动负债合计 */
    var totalCurLiab: BigDecimal? = null,

    /** 应付债券 */
    var bondPayable: BigDecimal? = null,

    /** 长期应付款 */
    var ltPayable: BigDecimal? = null,

    /** 专项应付款 */
    var specificPayables: BigDecimal? = null,

    /** 预计负债 */
    var estimatedLiab: BigDecimal? = null,

    /** 递延所得税负债 */
    var deferTaxLiab: BigDecimal? = null,

    /** 递延收益-非流动负债 */
    var deferIncNonCurLiab: BigDecimal? = null,

    /** 其他非流动负债 */
    var othNcl: BigDecimal? = null,

    /** 非流动负债合计 */
    var totalNcl: BigDecimal? = null,

    /** 同业和其它金融机构存放款项 */
    var deposOthBfi: BigDecimal? = null,

    /** 衍生金融负债 */
    var derivLiab: BigDecimal? = null,

    /** 吸收存款 */
    var depos: BigDecimal? = null,

    /** 代理业务负债 */
    var agencyBusLiab: BigDecimal? = null,

    /** 其他负债 */
    var othLiab: BigDecimal? = null,

    /** 预收保费 */
    var premReceivAdva: BigDecimal? = null,

    /** 存入保证金 */
    var deposReceived: BigDecimal? = null,

    /** 保户储金及投资款 */
    var phInvest: BigDecimal? = null,

    /** 未到期责任准备金 */
    var reserUnePrem: BigDecimal? = null,

    /** 未决赔款准备金 */
    var reserOutstdClaims: BigDecimal? = null,

    /** 寿险责任准备金 */
    var reserLinsLiab: BigDecimal? = null,

    /** 长期健康险责任准备金 */
    var reserLthinsLiab: BigDecimal? = null,

    /** 独立账户负债 */
    var indeptAccLiab: BigDecimal? = null,

    /** 其中:质押借款 */
    var pledgeBorr: BigDecimal? = null,

    /** 应付赔付款 */
    var indemPayable: BigDecimal? = null,

    /** 应付保单红利 */
    var policyDivPayable: BigDecimal? = null,

    /** 负债合计 */
    var totalLiab: BigDecimal? = null,

    /** 减:库存股 */
    var treasuryShare: BigDecimal? = null,

    /** 一般风险准备 */
    var ordinRiskReser: BigDecimal? = null,

    /** 外币报表折算差额 */
    var forexDiffer: BigDecimal? = null,

    /** 未确认的投资损失 */
    var investLossUnconf: BigDecimal? = null,

    /** 少数股东权益 */
    var minorityInt: BigDecimal? = null,

    /** 股东权益合计(不含少数股东权益) */
    var totalHldrEqyExcMinInt: BigDecimal? = null,

    /** 股东权益合计(含少数股东权益) */
    var totalHldrEqyIncMinInt: BigDecimal? = null,

    /** 负债及股东权益总计 */
    var totalLiabHldrEqy: BigDecimal? = null,

    /** 长期应付职工薪酬 */
    var ltPayrollPayable: BigDecimal? = null,

    /** 其他综合收益 */
    var othCompIncome: BigDecimal? = null,

    /** 其他权益工具 */
    var othEqtTools: BigDecimal? = null,

    /** 其他权益工具(优先股) */
    var othEqtToolsPShr: BigDecimal? = null,

    /** 融出资金 */
    var lendingFunds: BigDecimal? = null,

    /** 应收款项 */
    var accReceivable: BigDecimal? = null,

    /** 应付短期融资款 */
    var stFinPayable: BigDecimal? = null,

    /** 应付款项 */
    var payables: BigDecimal? = null,

    /** 持有待售的资产 */
    var hfsAssets: BigDecimal? = null,

    /** 持有待售的负债 */
    var hfsSales: BigDecimal? = null,

    /** 以摊余成本计量的金融资产 */
    var costFinAssets: BigDecimal? = null,

    /** 以公允价值计量且其变动计入其他综合收益的金融资产 */
    var fairValueFinAssets: BigDecimal? = null,

    /** 在建工程(合计)(元) */
    var cipTotal: BigDecimal? = null,

    /** 其他应付款(合计)(元) */
    var othPayTotal: BigDecimal? = null,

    /** 长期应付款(合计)(元) */
    var longPayTotal: BigDecimal? = null,

    /** 债权投资(元) */
    var debtInvest: BigDecimal? = null,

    /** 其他债权投资(元) */
    var othDebtInvest: BigDecimal? = null,

    /** 其他权益工具投资(元)（文档标 N，默认不返回） */
    var othEqInvest: BigDecimal? = null,

    /** 其他非流动金融资产(元)（文档标 N，默认不返回） */
    var othIlliqFinAssets: BigDecimal? = null,

    /** 其他权益工具:永续债(元)（文档标 N，默认不返回） */
    var othEqPpbond: BigDecimal? = null,

    /** 应收款项融资（文档标 N，默认不返回） */
    var receivFinancing: BigDecimal? = null,

    /** 使用权资产（文档标 N，默认不返回） */
    var useRightAssets: BigDecimal? = null,

    /** 租赁负债（文档标 N，默认不返回） */
    var leaseLiab: BigDecimal? = null,

    /** 合同资产 */
    var contractAssets: BigDecimal? = null,

    /** 合同负债 */
    var contractLiab: BigDecimal? = null,

    /** 应收票据及应收账款 */
    var accountsReceivBill: BigDecimal? = null,

    /** 应付票据及应付账款 */
    var accountsPay: BigDecimal? = null,

    /** 其他应收款(合计)（元） */
    var othRcvTotal: BigDecimal? = null,

    /** 固定资产(合计)(元) */
    var fixAssetsTotal: BigDecimal? = null,

    /** 更新标识：1 最新，0 修正前 */
    var updateFlag: String? = null
)
