package com.example.StocktKtService.model.reptilecallv2

import com.example.StocktKtService.model.reptilecall.AkshareResponse
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import java.math.BigDecimal

/**
 * 三大报表（利润表 / 资产负债表 / 现金流量表）的 **v2 报文模型**（与 reptilecallv2/AkshareClient 一一对应）。
 *
 * 对应 Python 服务三个「单只股票」接口：
 *  - GET /api/v2/stocks/get-income-statement   （tushare income_vip）
 *  - GET /api/v2/stocks/get-balance-sheet      （tushare balancesheet_vip）
 *  - GET /api/v2/stocks/get-cashflow-statement （tushare cashflow_vip）
 *
 * 与关键指标（AkshareStockIndicatorItem）同一套约定：
 * 1. 字段全部可空：tushare 对大量科目返回 null（尤其非本行业科目），缺字段不能让整包反序列化失败；
 * 2. 数值用 BigDecimal?：金额字段量级大（千亿级）且列类型是 DECIMAL(28,6)，Double 会引入二进制误差；
 * 3. 表头字段（ts_code / ann_date / f_ann_date / end_date / report_type / comp_type / end_type / update_flag）
 *    保持 String?：tushare 给的是 "YYYYMMDD" 文本或 "1"/"2"，转换交给 SyncService；
 * 4. @JsonIgnoreProperties(ignoreUnknown = true)：Python 侧模型开了 extra="allow"，
 *    上游新增科目会原样透传，未知键必须忽略而不是整包失败。
 *
 * 内部模型，只用于反序列化，不对外暴露；同步接口出参仍是 SyncResult。
 */


// ============================ 利润表 AkshareIncomeStatementItem（v2 / tushare income_vip） ============================

/**
 * 利润表单条记录（一行 = 一只股票一个报告期的一种报表类型），字段名与 Python 侧 IncomeStatementItem 完全一致。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AkshareIncomeStatementItem(
    /** TS 代码 */
    @JsonProperty("ts_code") val tsCode: String? = null,
    /** 公告日期，格式 YYYYMMDD */
    @JsonProperty("ann_date") val annDate: String? = null,
    /** 实际公告日期，格式 YYYYMMDD */
    @JsonProperty("f_ann_date") val fAnnDate: String? = null,
    /** 报告期，格式 YYYYMMDD */
    @JsonProperty("end_date") val endDate: String? = null,
    /** 报告类型：1 合并报表（累计）/ 2 单季合并 */
    @JsonProperty("report_type") val reportType: String? = null,
    /** 公司类型：1 一般工商业 / 2 银行 / 3 保险 / 4 证券 / 7 多元金融 */
    @JsonProperty("comp_type") val compType: String? = null,
    /** 报告期类型 */
    @JsonProperty("end_type") val endType: String? = null,
    /** 基本每股收益 */
    @JsonProperty("basic_eps") val basicEps: BigDecimal? = null,
    /** 稀释每股收益 */
    @JsonProperty("diluted_eps") val dilutedEps: BigDecimal? = null,
    /** 营业总收入 */
    @JsonProperty("total_revenue") val totalRevenue: BigDecimal? = null,
    /** 营业收入 */
    @JsonProperty("revenue") val revenue: BigDecimal? = null,
    /** 利息收入 */
    @JsonProperty("int_income") val intIncome: BigDecimal? = null,
    /** 已赚保费 */
    @JsonProperty("prem_earned") val premEarned: BigDecimal? = null,
    /** 手续费及佣金收入 */
    @JsonProperty("comm_income") val commIncome: BigDecimal? = null,
    /** 手续费及佣金净收入 */
    @JsonProperty("n_commis_income") val nCommisIncome: BigDecimal? = null,
    /** 其他经营净收益 */
    @JsonProperty("n_oth_income") val nOthIncome: BigDecimal? = null,
    /** 加:其他业务净收益 */
    @JsonProperty("n_oth_b_income") val nOthBIncome: BigDecimal? = null,
    /** 保险业务收入 */
    @JsonProperty("prem_income") val premIncome: BigDecimal? = null,
    /** 减:分出保费 */
    @JsonProperty("out_prem") val outPrem: BigDecimal? = null,
    /** 提取未到期责任准备金 */
    @JsonProperty("une_prem_reser") val unePremReser: BigDecimal? = null,
    /** 其中:分保费收入 */
    @JsonProperty("reins_income") val reinsIncome: BigDecimal? = null,
    /** 代理买卖证券业务净收入 */
    @JsonProperty("n_sec_tb_income") val nSecTbIncome: BigDecimal? = null,
    /** 证券承销业务净收入 */
    @JsonProperty("n_sec_uw_income") val nSecUwIncome: BigDecimal? = null,
    /** 受托客户资产管理业务净收入 */
    @JsonProperty("n_asset_mg_income") val nAssetMgIncome: BigDecimal? = null,
    /** 其他业务收入 */
    @JsonProperty("oth_b_income") val othBIncome: BigDecimal? = null,
    /** 加:公允价值变动净收益 */
    @JsonProperty("fv_value_chg_gain") val fvValueChgGain: BigDecimal? = null,
    /** 加:投资净收益 */
    @JsonProperty("invest_income") val investIncome: BigDecimal? = null,
    /** 其中:对联营企业和合营企业的投资收益 */
    @JsonProperty("ass_invest_income") val assInvestIncome: BigDecimal? = null,
    /** 加:汇兑净收益 */
    @JsonProperty("forex_gain") val forexGain: BigDecimal? = null,
    /** 营业总成本 */
    @JsonProperty("total_cogs") val totalCogs: BigDecimal? = null,
    /** 减:营业成本 */
    @JsonProperty("oper_cost") val operCost: BigDecimal? = null,
    /** 减:利息支出 */
    @JsonProperty("int_exp") val intExp: BigDecimal? = null,
    /** 减:手续费及佣金支出 */
    @JsonProperty("comm_exp") val commExp: BigDecimal? = null,
    /** 减:营业税金及附加 */
    @JsonProperty("biz_tax_surchg") val bizTaxSurchg: BigDecimal? = null,
    /** 减:销售费用 */
    @JsonProperty("sell_exp") val sellExp: BigDecimal? = null,
    /** 减:管理费用 */
    @JsonProperty("admin_exp") val adminExp: BigDecimal? = null,
    /** 减:财务费用 */
    @JsonProperty("fin_exp") val finExp: BigDecimal? = null,
    /** 减:资产减值损失 */
    @JsonProperty("assets_impair_loss") val assetsImpairLoss: BigDecimal? = null,
    /** 退保金 */
    @JsonProperty("prem_refund") val premRefund: BigDecimal? = null,
    /** 赔付总支出 */
    @JsonProperty("compens_payout") val compensPayout: BigDecimal? = null,
    /** 提取保险责任准备金 */
    @JsonProperty("reser_insur_liab") val reserInsurLiab: BigDecimal? = null,
    /** 保户红利支出 */
    @JsonProperty("div_payt") val divPayt: BigDecimal? = null,
    /** 分保费用 */
    @JsonProperty("reins_exp") val reinsExp: BigDecimal? = null,
    /** 营业支出 */
    @JsonProperty("oper_exp") val operExp: BigDecimal? = null,
    /** 减:摊回赔付支出 */
    @JsonProperty("compens_payout_refu") val compensPayoutRefu: BigDecimal? = null,
    /** 减:摊回保险责任准备金 */
    @JsonProperty("insur_reser_refu") val insurReserRefu: BigDecimal? = null,
    /** 减:摊回分保费用 */
    @JsonProperty("reins_cost_refund") val reinsCostRefund: BigDecimal? = null,
    /** 其他业务成本 */
    @JsonProperty("other_bus_cost") val otherBusCost: BigDecimal? = null,
    /** 营业利润 */
    @JsonProperty("operate_profit") val operateProfit: BigDecimal? = null,
    /** 加:营业外收入 */
    @JsonProperty("non_oper_income") val nonOperIncome: BigDecimal? = null,
    /** 减:营业外支出 */
    @JsonProperty("non_oper_exp") val nonOperExp: BigDecimal? = null,
    /** 其中:减:非流动资产处置净损失 */
    @JsonProperty("nca_disploss") val ncaDisploss: BigDecimal? = null,
    /** 利润总额 */
    @JsonProperty("total_profit") val totalProfit: BigDecimal? = null,
    /** 所得税费用 */
    @JsonProperty("income_tax") val incomeTax: BigDecimal? = null,
    /** 净利润(含少数股东损益) */
    @JsonProperty("n_income") val nIncome: BigDecimal? = null,
    /** 净利润(不含少数股东损益) */
    @JsonProperty("n_income_attr_p") val nIncomeAttrP: BigDecimal? = null,
    /** 少数股东损益 */
    @JsonProperty("minority_gain") val minorityGain: BigDecimal? = null,
    /** 其他综合收益 */
    @JsonProperty("oth_compr_income") val othComprIncome: BigDecimal? = null,
    /** 综合收益总额 */
    @JsonProperty("t_compr_income") val tComprIncome: BigDecimal? = null,
    /** 归属于母公司(或股东)的综合收益总额 */
    @JsonProperty("compr_inc_attr_p") val comprIncAttrP: BigDecimal? = null,
    /** 归属于少数股东的综合收益总额 */
    @JsonProperty("compr_inc_attr_m_s") val comprIncAttrMS: BigDecimal? = null,
    /** 息税前利润 */
    @JsonProperty("ebit") val ebit: BigDecimal? = null,
    /** 息税折旧摊销前利润 */
    @JsonProperty("ebitda") val ebitda: BigDecimal? = null,
    /** 保险业务支出 */
    @JsonProperty("insurance_exp") val insuranceExp: BigDecimal? = null,
    /** 年初未分配利润 */
    @JsonProperty("undist_profit") val undistProfit: BigDecimal? = null,
    /** 可分配利润 */
    @JsonProperty("distable_profit") val distableProfit: BigDecimal? = null,
    /** 研发费用 */
    @JsonProperty("rd_exp") val rdExp: BigDecimal? = null,
    /** 财务费用:利息费用 */
    @JsonProperty("fin_exp_int_exp") val finExpIntExp: BigDecimal? = null,
    /** 财务费用:利息收入 */
    @JsonProperty("fin_exp_int_inc") val finExpIntInc: BigDecimal? = null,
    /** 盈余公积转入 */
    @JsonProperty("transfer_surplus_rese") val transferSurplusRese: BigDecimal? = null,
    /** 住房周转金转入 */
    @JsonProperty("transfer_housing_imprest") val transferHousingImprest: BigDecimal? = null,
    /** 其他转入 */
    @JsonProperty("transfer_oth") val transferOth: BigDecimal? = null,
    /** 调整以前年度损益 */
    @JsonProperty("adj_lossgain") val adjLossgain: BigDecimal? = null,
    /** 提取法定盈余公积 */
    @JsonProperty("withdra_legal_surplus") val withdraLegalSurplus: BigDecimal? = null,
    /** 提取法定公益金 */
    @JsonProperty("withdra_legal_pubfund") val withdraLegalPubfund: BigDecimal? = null,
    /** 提取企业发展基金 */
    @JsonProperty("withdra_biz_devfund") val withdraBizDevfund: BigDecimal? = null,
    /** 提取储备基金 */
    @JsonProperty("withdra_rese_fund") val withdraReseFund: BigDecimal? = null,
    /** 提取任意盈余公积金 */
    @JsonProperty("withdra_oth_ersu") val withdraOthErsu: BigDecimal? = null,
    /** 职工奖金福利 */
    @JsonProperty("workers_welfare") val workersWelfare: BigDecimal? = null,
    /** 可供股东分配的利润 */
    @JsonProperty("distr_profit_shrhder") val distrProfitShrhder: BigDecimal? = null,
    /** 应付优先股股利 */
    @JsonProperty("prfshare_payable_dvd") val prfsharePayableDvd: BigDecimal? = null,
    /** 应付普通股股利 */
    @JsonProperty("comshare_payable_dvd") val comsharePayableDvd: BigDecimal? = null,
    /** 转作股本的普通股股利 */
    @JsonProperty("capit_comstock_div") val capitComstockDiv: BigDecimal? = null,
    /** 扣除非经常性损益后的净利润（更正前）（文档标 N，默认不返回） */
    @JsonProperty("net_after_nr_lp_correct") val netAfterNrLpCorrect: BigDecimal? = null,
    /** 信用减值损失（文档标 N，默认不返回） */
    @JsonProperty("credit_impa_loss") val creditImpaLoss: BigDecimal? = null,
    /** 净敞口套期收益（文档标 N，默认不返回） */
    @JsonProperty("net_expo_hedging_benefits") val netExpoHedgingBenefits: BigDecimal? = null,
    /** 其他资产减值损失（文档标 N，默认不返回） */
    @JsonProperty("oth_impair_loss_assets") val othImpairLossAssets: BigDecimal? = null,
    /** 营业总成本（二），口径不含信用减值损失及资产减值损失（文档标 N，默认不返回） */
    @JsonProperty("total_opcost") val totalOpcost: BigDecimal? = null,
    /** 以摊余成本计量的金融资产终止确认收益（文档标 N，默认不返回） */
    @JsonProperty("amodcost_fin_assets") val amodcostFinAssets: BigDecimal? = null,
    /** 其他收益（文档标 N，默认不返回） */
    @JsonProperty("oth_income") val othIncome: BigDecimal? = null,
    /** 资产处置收益（文档标 N，默认不返回） */
    @JsonProperty("asset_disp_income") val assetDispIncome: BigDecimal? = null,
    /** 持续经营净利润（文档标 N，默认不返回） */
    @JsonProperty("continued_net_profit") val continuedNetProfit: BigDecimal? = null,
    /** 终止经营净利润（文档标 N，默认不返回） */
    @JsonProperty("end_net_profit") val endNetProfit: BigDecimal? = null,
    /** 更新标识：1 最新，0 修正前 */
    @JsonProperty("update_flag") val updateFlag: String? = null
)

/**
 * data 层级：items 是报表记录；total 是上游返回条数；
 * truncated=true 表示触及 tushare 单次上限 10000 行，数据可能不完整（同步按单只股票拉全历史，实测不会触顶）。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AkshareIncomeStatementData(
    @JsonProperty("items") val items: List<AkshareIncomeStatementItem>? = null,
    @JsonProperty("total") val total: Int? = null,
    @JsonProperty("truncated") val truncated: Boolean? = null
)

data class AkshareIncomeStatementResponse(
    @JsonProperty("code") override val code: Int? = null,
    @JsonProperty("msg") override val msg: String? = null,
    @JsonProperty("data") val data: AkshareIncomeStatementData? = null
) : AkshareResponse


// ============================ 资产负债表 AkshareBalanceSheetItem（v2 / tushare balancesheet_vip） ============================

/**
 * 资产负债表单条记录（一行 = 一只股票一个报告期的一种报表类型），字段名与 Python 侧 BalanceSheetItem 完全一致。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AkshareBalanceSheetItem(
    /** TS股票代码 */
    @JsonProperty("ts_code") val tsCode: String? = null,
    /** 公告日期 */
    @JsonProperty("ann_date") val annDate: String? = null,
    /** 实际公告日期 */
    @JsonProperty("f_ann_date") val fAnnDate: String? = null,
    /** 报告期 */
    @JsonProperty("end_date") val endDate: String? = null,
    /** 报表类型：1 合并报表 / 2 单季合并 */
    @JsonProperty("report_type") val reportType: String? = null,
    /** 公司类型（1一般工商业2银行3保险4证券7多元金融） */
    @JsonProperty("comp_type") val compType: String? = null,
    /** 报告期类型 */
    @JsonProperty("end_type") val endType: String? = null,
    /** 期末总股本（股） */
    @JsonProperty("total_share") val totalShare: BigDecimal? = null,
    /** 资本公积金 */
    @JsonProperty("cap_rese") val capRese: BigDecimal? = null,
    /** 未分配利润 */
    @JsonProperty("undistr_porfit") val undistrPorfit: BigDecimal? = null,
    /** 盈余公积金 */
    @JsonProperty("surplus_rese") val surplusRese: BigDecimal? = null,
    /** 专项储备 */
    @JsonProperty("special_rese") val specialRese: BigDecimal? = null,
    /** 货币资金 */
    @JsonProperty("money_cap") val moneyCap: BigDecimal? = null,
    /** 交易性金融资产 */
    @JsonProperty("trad_asset") val tradAsset: BigDecimal? = null,
    /** 应收票据 */
    @JsonProperty("notes_receiv") val notesReceiv: BigDecimal? = null,
    /** 应收账款 */
    @JsonProperty("accounts_receiv") val accountsReceiv: BigDecimal? = null,
    /** 其他应收款 */
    @JsonProperty("oth_receiv") val othReceiv: BigDecimal? = null,
    /** 预付款项 */
    @JsonProperty("prepayment") val prepayment: BigDecimal? = null,
    /** 应收股利 */
    @JsonProperty("div_receiv") val divReceiv: BigDecimal? = null,
    /** 应收利息 */
    @JsonProperty("int_receiv") val intReceiv: BigDecimal? = null,
    /** 存货 */
    @JsonProperty("inventories") val inventories: BigDecimal? = null,
    /** 待摊费用 */
    @JsonProperty("amor_exp") val amorExp: BigDecimal? = null,
    /** 一年内到期的非流动资产 */
    @JsonProperty("nca_within_1y") val ncaWithin1y: BigDecimal? = null,
    /** 结算备付金 */
    @JsonProperty("sett_rsrv") val settRsrv: BigDecimal? = null,
    /** 拆出资金 */
    @JsonProperty("loanto_oth_bank_fi") val loantoOthBankFi: BigDecimal? = null,
    /** 应收保费 */
    @JsonProperty("premium_receiv") val premiumReceiv: BigDecimal? = null,
    /** 应收分保账款 */
    @JsonProperty("reinsur_receiv") val reinsurReceiv: BigDecimal? = null,
    /** 应收分保合同准备金 */
    @JsonProperty("reinsur_res_receiv") val reinsurResReceiv: BigDecimal? = null,
    /** 买入返售金融资产 */
    @JsonProperty("pur_resale_fa") val purResaleFa: BigDecimal? = null,
    /** 其他流动资产 */
    @JsonProperty("oth_cur_assets") val othCurAssets: BigDecimal? = null,
    /** 流动资产合计 */
    @JsonProperty("total_cur_assets") val totalCurAssets: BigDecimal? = null,
    /** 可供出售金融资产 */
    @JsonProperty("fa_avail_for_sale") val faAvailForSale: BigDecimal? = null,
    /** 持有至到期投资 */
    @JsonProperty("htm_invest") val htmInvest: BigDecimal? = null,
    /** 长期股权投资 */
    @JsonProperty("lt_eqt_invest") val ltEqtInvest: BigDecimal? = null,
    /** 投资性房地产 */
    @JsonProperty("invest_real_estate") val investRealEstate: BigDecimal? = null,
    /** 定期存款 */
    @JsonProperty("time_deposits") val timeDeposits: BigDecimal? = null,
    /** 其他资产 */
    @JsonProperty("oth_assets") val othAssets: BigDecimal? = null,
    /** 长期应收款 */
    @JsonProperty("lt_rec") val ltRec: BigDecimal? = null,
    /** 固定资产 */
    @JsonProperty("fix_assets") val fixAssets: BigDecimal? = null,
    /** 在建工程 */
    @JsonProperty("cip") val cip: BigDecimal? = null,
    /** 工程物资 */
    @JsonProperty("const_materials") val constMaterials: BigDecimal? = null,
    /** 固定资产清理 */
    @JsonProperty("fixed_assets_disp") val fixedAssetsDisp: BigDecimal? = null,
    /** 生产性生物资产 */
    @JsonProperty("produc_bio_assets") val producBioAssets: BigDecimal? = null,
    /** 油气资产 */
    @JsonProperty("oil_and_gas_assets") val oilAndGasAssets: BigDecimal? = null,
    /** 无形资产 */
    @JsonProperty("intan_assets") val intanAssets: BigDecimal? = null,
    /** 研发支出 */
    @JsonProperty("r_and_d") val rAndD: BigDecimal? = null,
    /** 商誉 */
    @JsonProperty("goodwill") val goodwill: BigDecimal? = null,
    /** 长期待摊费用 */
    @JsonProperty("lt_amor_exp") val ltAmorExp: BigDecimal? = null,
    /** 递延所得税资产 */
    @JsonProperty("defer_tax_assets") val deferTaxAssets: BigDecimal? = null,
    /** 发放贷款及垫款 */
    @JsonProperty("decr_in_disbur") val decrInDisbur: BigDecimal? = null,
    /** 其他非流动资产 */
    @JsonProperty("oth_nca") val othNca: BigDecimal? = null,
    /** 非流动资产合计 */
    @JsonProperty("total_nca") val totalNca: BigDecimal? = null,
    /** 现金及存放中央银行款项 */
    @JsonProperty("cash_reser_cb") val cashReserCb: BigDecimal? = null,
    /** 存放同业和其它金融机构款项 */
    @JsonProperty("depos_in_oth_bfi") val deposInOthBfi: BigDecimal? = null,
    /** 贵金属 */
    @JsonProperty("prec_metals") val precMetals: BigDecimal? = null,
    /** 衍生金融资产 */
    @JsonProperty("deriv_assets") val derivAssets: BigDecimal? = null,
    /** 应收分保未到期责任准备金 */
    @JsonProperty("rr_reins_une_prem") val rrReinsUnePrem: BigDecimal? = null,
    /** 应收分保未决赔款准备金 */
    @JsonProperty("rr_reins_outstd_cla") val rrReinsOutstdCla: BigDecimal? = null,
    /** 应收分保寿险责任准备金 */
    @JsonProperty("rr_reins_lins_liab") val rrReinsLinsLiab: BigDecimal? = null,
    /** 应收分保长期健康险责任准备金 */
    @JsonProperty("rr_reins_lthins_liab") val rrReinsLthinsLiab: BigDecimal? = null,
    /** 存出保证金 */
    @JsonProperty("refund_depos") val refundDepos: BigDecimal? = null,
    /** 保户质押贷款 */
    @JsonProperty("ph_pledge_loans") val phPledgeLoans: BigDecimal? = null,
    /** 存出资本保证金 */
    @JsonProperty("refund_cap_depos") val refundCapDepos: BigDecimal? = null,
    /** 独立账户资产 */
    @JsonProperty("indep_acct_assets") val indepAcctAssets: BigDecimal? = null,
    /** 其中：客户资金存款 */
    @JsonProperty("client_depos") val clientDepos: BigDecimal? = null,
    /** 其中：客户备付金 */
    @JsonProperty("client_prov") val clientProv: BigDecimal? = null,
    /** 其中:交易席位费 */
    @JsonProperty("transac_seat_fee") val transacSeatFee: BigDecimal? = null,
    /** 应收款项类投资 */
    @JsonProperty("invest_as_receiv") val investAsReceiv: BigDecimal? = null,
    /** 资产总计 */
    @JsonProperty("total_assets") val totalAssets: BigDecimal? = null,
    /** 长期借款 */
    @JsonProperty("lt_borr") val ltBorr: BigDecimal? = null,
    /** 短期借款 */
    @JsonProperty("st_borr") val stBorr: BigDecimal? = null,
    /** 向中央银行借款 */
    @JsonProperty("cb_borr") val cbBorr: BigDecimal? = null,
    /** 吸收存款及同业存放 */
    @JsonProperty("depos_ib_deposits") val deposIbDeposits: BigDecimal? = null,
    /** 拆入资金 */
    @JsonProperty("loan_oth_bank") val loanOthBank: BigDecimal? = null,
    /** 交易性金融负债 */
    @JsonProperty("trading_fl") val tradingFl: BigDecimal? = null,
    /** 应付票据 */
    @JsonProperty("notes_payable") val notesPayable: BigDecimal? = null,
    /** 应付账款 */
    @JsonProperty("acct_payable") val acctPayable: BigDecimal? = null,
    /** 预收款项 */
    @JsonProperty("adv_receipts") val advReceipts: BigDecimal? = null,
    /** 卖出回购金融资产款 */
    @JsonProperty("sold_for_repur_fa") val soldForRepurFa: BigDecimal? = null,
    /** 应付手续费及佣金 */
    @JsonProperty("comm_payable") val commPayable: BigDecimal? = null,
    /** 应付职工薪酬 */
    @JsonProperty("payroll_payable") val payrollPayable: BigDecimal? = null,
    /** 应交税费 */
    @JsonProperty("taxes_payable") val taxesPayable: BigDecimal? = null,
    /** 应付利息 */
    @JsonProperty("int_payable") val intPayable: BigDecimal? = null,
    /** 应付股利 */
    @JsonProperty("div_payable") val divPayable: BigDecimal? = null,
    /** 其他应付款 */
    @JsonProperty("oth_payable") val othPayable: BigDecimal? = null,
    /** 预提费用 */
    @JsonProperty("acc_exp") val accExp: BigDecimal? = null,
    /** 递延收益 */
    @JsonProperty("deferred_inc") val deferredInc: BigDecimal? = null,
    /** 应付短期债券 */
    @JsonProperty("st_bonds_payable") val stBondsPayable: BigDecimal? = null,
    /** 应付分保账款 */
    @JsonProperty("payable_to_reinsurer") val payableToReinsurer: BigDecimal? = null,
    /** 保险合同准备金 */
    @JsonProperty("rsrv_insur_cont") val rsrvInsurCont: BigDecimal? = null,
    /** 代理买卖证券款 */
    @JsonProperty("acting_trading_sec") val actingTradingSec: BigDecimal? = null,
    /** 代理承销证券款 */
    @JsonProperty("acting_uw_sec") val actingUwSec: BigDecimal? = null,
    /** 一年内到期的非流动负债 */
    @JsonProperty("non_cur_liab_due_1y") val nonCurLiabDue1y: BigDecimal? = null,
    /** 其他流动负债 */
    @JsonProperty("oth_cur_liab") val othCurLiab: BigDecimal? = null,
    /** 流动负债合计 */
    @JsonProperty("total_cur_liab") val totalCurLiab: BigDecimal? = null,
    /** 应付债券 */
    @JsonProperty("bond_payable") val bondPayable: BigDecimal? = null,
    /** 长期应付款 */
    @JsonProperty("lt_payable") val ltPayable: BigDecimal? = null,
    /** 专项应付款 */
    @JsonProperty("specific_payables") val specificPayables: BigDecimal? = null,
    /** 预计负债 */
    @JsonProperty("estimated_liab") val estimatedLiab: BigDecimal? = null,
    /** 递延所得税负债 */
    @JsonProperty("defer_tax_liab") val deferTaxLiab: BigDecimal? = null,
    /** 递延收益-非流动负债 */
    @JsonProperty("defer_inc_non_cur_liab") val deferIncNonCurLiab: BigDecimal? = null,
    /** 其他非流动负债 */
    @JsonProperty("oth_ncl") val othNcl: BigDecimal? = null,
    /** 非流动负债合计 */
    @JsonProperty("total_ncl") val totalNcl: BigDecimal? = null,
    /** 同业和其它金融机构存放款项 */
    @JsonProperty("depos_oth_bfi") val deposOthBfi: BigDecimal? = null,
    /** 衍生金融负债 */
    @JsonProperty("deriv_liab") val derivLiab: BigDecimal? = null,
    /** 吸收存款 */
    @JsonProperty("depos") val depos: BigDecimal? = null,
    /** 代理业务负债 */
    @JsonProperty("agency_bus_liab") val agencyBusLiab: BigDecimal? = null,
    /** 其他负债 */
    @JsonProperty("oth_liab") val othLiab: BigDecimal? = null,
    /** 预收保费 */
    @JsonProperty("prem_receiv_adva") val premReceivAdva: BigDecimal? = null,
    /** 存入保证金 */
    @JsonProperty("depos_received") val deposReceived: BigDecimal? = null,
    /** 保户储金及投资款 */
    @JsonProperty("ph_invest") val phInvest: BigDecimal? = null,
    /** 未到期责任准备金 */
    @JsonProperty("reser_une_prem") val reserUnePrem: BigDecimal? = null,
    /** 未决赔款准备金 */
    @JsonProperty("reser_outstd_claims") val reserOutstdClaims: BigDecimal? = null,
    /** 寿险责任准备金 */
    @JsonProperty("reser_lins_liab") val reserLinsLiab: BigDecimal? = null,
    /** 长期健康险责任准备金 */
    @JsonProperty("reser_lthins_liab") val reserLthinsLiab: BigDecimal? = null,
    /** 独立账户负债 */
    @JsonProperty("indept_acc_liab") val indeptAccLiab: BigDecimal? = null,
    /** 其中:质押借款 */
    @JsonProperty("pledge_borr") val pledgeBorr: BigDecimal? = null,
    /** 应付赔付款 */
    @JsonProperty("indem_payable") val indemPayable: BigDecimal? = null,
    /** 应付保单红利 */
    @JsonProperty("policy_div_payable") val policyDivPayable: BigDecimal? = null,
    /** 负债合计 */
    @JsonProperty("total_liab") val totalLiab: BigDecimal? = null,
    /** 减:库存股 */
    @JsonProperty("treasury_share") val treasuryShare: BigDecimal? = null,
    /** 一般风险准备 */
    @JsonProperty("ordin_risk_reser") val ordinRiskReser: BigDecimal? = null,
    /** 外币报表折算差额 */
    @JsonProperty("forex_differ") val forexDiffer: BigDecimal? = null,
    /** 未确认的投资损失 */
    @JsonProperty("invest_loss_unconf") val investLossUnconf: BigDecimal? = null,
    /** 少数股东权益 */
    @JsonProperty("minority_int") val minorityInt: BigDecimal? = null,
    /** 股东权益合计(不含少数股东权益) */
    @JsonProperty("total_hldr_eqy_exc_min_int") val totalHldrEqyExcMinInt: BigDecimal? = null,
    /** 股东权益合计(含少数股东权益) */
    @JsonProperty("total_hldr_eqy_inc_min_int") val totalHldrEqyIncMinInt: BigDecimal? = null,
    /** 负债及股东权益总计 */
    @JsonProperty("total_liab_hldr_eqy") val totalLiabHldrEqy: BigDecimal? = null,
    /** 长期应付职工薪酬 */
    @JsonProperty("lt_payroll_payable") val ltPayrollPayable: BigDecimal? = null,
    /** 其他综合收益 */
    @JsonProperty("oth_comp_income") val othCompIncome: BigDecimal? = null,
    /** 其他权益工具 */
    @JsonProperty("oth_eqt_tools") val othEqtTools: BigDecimal? = null,
    /** 其他权益工具(优先股) */
    @JsonProperty("oth_eqt_tools_p_shr") val othEqtToolsPShr: BigDecimal? = null,
    /** 融出资金 */
    @JsonProperty("lending_funds") val lendingFunds: BigDecimal? = null,
    /** 应收款项 */
    @JsonProperty("acc_receivable") val accReceivable: BigDecimal? = null,
    /** 应付短期融资款 */
    @JsonProperty("st_fin_payable") val stFinPayable: BigDecimal? = null,
    /** 应付款项 */
    @JsonProperty("payables") val payables: BigDecimal? = null,
    /** 持有待售的资产 */
    @JsonProperty("hfs_assets") val hfsAssets: BigDecimal? = null,
    /** 持有待售的负债 */
    @JsonProperty("hfs_sales") val hfsSales: BigDecimal? = null,
    /** 以摊余成本计量的金融资产 */
    @JsonProperty("cost_fin_assets") val costFinAssets: BigDecimal? = null,
    /** 以公允价值计量且其变动计入其他综合收益的金融资产 */
    @JsonProperty("fair_value_fin_assets") val fairValueFinAssets: BigDecimal? = null,
    /** 在建工程(合计)(元) */
    @JsonProperty("cip_total") val cipTotal: BigDecimal? = null,
    /** 其他应付款(合计)(元) */
    @JsonProperty("oth_pay_total") val othPayTotal: BigDecimal? = null,
    /** 长期应付款(合计)(元) */
    @JsonProperty("long_pay_total") val longPayTotal: BigDecimal? = null,
    /** 债权投资(元) */
    @JsonProperty("debt_invest") val debtInvest: BigDecimal? = null,
    /** 其他债权投资(元) */
    @JsonProperty("oth_debt_invest") val othDebtInvest: BigDecimal? = null,
    /** 其他权益工具投资(元)（文档标 N，默认不返回） */
    @JsonProperty("oth_eq_invest") val othEqInvest: BigDecimal? = null,
    /** 其他非流动金融资产(元)（文档标 N，默认不返回） */
    @JsonProperty("oth_illiq_fin_assets") val othIlliqFinAssets: BigDecimal? = null,
    /** 其他权益工具:永续债(元)（文档标 N，默认不返回） */
    @JsonProperty("oth_eq_ppbond") val othEqPpbond: BigDecimal? = null,
    /** 应收款项融资（文档标 N，默认不返回） */
    @JsonProperty("receiv_financing") val receivFinancing: BigDecimal? = null,
    /** 使用权资产（文档标 N，默认不返回） */
    @JsonProperty("use_right_assets") val useRightAssets: BigDecimal? = null,
    /** 租赁负债（文档标 N，默认不返回） */
    @JsonProperty("lease_liab") val leaseLiab: BigDecimal? = null,
    /** 合同资产 */
    @JsonProperty("contract_assets") val contractAssets: BigDecimal? = null,
    /** 合同负债 */
    @JsonProperty("contract_liab") val contractLiab: BigDecimal? = null,
    /** 应收票据及应收账款 */
    @JsonProperty("accounts_receiv_bill") val accountsReceivBill: BigDecimal? = null,
    /** 应付票据及应付账款 */
    @JsonProperty("accounts_pay") val accountsPay: BigDecimal? = null,
    /** 其他应收款(合计)（元） */
    @JsonProperty("oth_rcv_total") val othRcvTotal: BigDecimal? = null,
    /** 固定资产(合计)(元) */
    @JsonProperty("fix_assets_total") val fixAssetsTotal: BigDecimal? = null,
    /** 更新标识：1 最新，0 修正前 */
    @JsonProperty("update_flag") val updateFlag: String? = null
)

/**
 * data 层级：items 是报表记录；total 是上游返回条数；
 * truncated=true 表示触及 tushare 单次上限 10000 行，数据可能不完整（同步按单只股票拉全历史，实测不会触顶）。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AkshareBalanceSheetData(
    @JsonProperty("items") val items: List<AkshareBalanceSheetItem>? = null,
    @JsonProperty("total") val total: Int? = null,
    @JsonProperty("truncated") val truncated: Boolean? = null
)

data class AkshareBalanceSheetResponse(
    @JsonProperty("code") override val code: Int? = null,
    @JsonProperty("msg") override val msg: String? = null,
    @JsonProperty("data") val data: AkshareBalanceSheetData? = null
) : AkshareResponse


// ============================ 现金流量表 AkshareCashflowStatementItem（v2 / tushare cashflow_vip） ============================

/**
 * 现金流量表单条记录（一行 = 一只股票一个报告期的一种报表类型），字段名与 Python 侧 CashflowItem 完全一致。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AkshareCashflowStatementItem(
    /** TS股票代码 */
    @JsonProperty("ts_code") val tsCode: String? = null,
    /** 公告日期 */
    @JsonProperty("ann_date") val annDate: String? = null,
    /** 实际公告日期 */
    @JsonProperty("f_ann_date") val fAnnDate: String? = null,
    /** 报告期 */
    @JsonProperty("end_date") val endDate: String? = null,
    /** 公司类型(1一般工商业2银行3保险4证券7多元金融) */
    @JsonProperty("comp_type") val compType: String? = null,
    /** 报表类型：1 合并报表 / 2 单季合并 */
    @JsonProperty("report_type") val reportType: String? = null,
    /** 报告期类型 */
    @JsonProperty("end_type") val endType: String? = null,
    /** 净利润 */
    @JsonProperty("net_profit") val netProfit: BigDecimal? = null,
    /** 财务费用 */
    @JsonProperty("finan_exp") val finanExp: BigDecimal? = null,
    /** 销售商品、提供劳务收到的现金 */
    @JsonProperty("c_fr_sale_sg") val cFrSaleSg: BigDecimal? = null,
    /** 收到的税费返还 */
    @JsonProperty("recp_tax_rends") val recpTaxRends: BigDecimal? = null,
    /** 客户存款和同业存放款项净增加额 */
    @JsonProperty("n_depos_incr_fi") val nDeposIncrFi: BigDecimal? = null,
    /** 向中央银行借款净增加额 */
    @JsonProperty("n_incr_loans_cb") val nIncrLoansCb: BigDecimal? = null,
    /** 向其他金融机构拆入资金净增加额 */
    @JsonProperty("n_inc_borr_oth_fi") val nIncBorrOthFi: BigDecimal? = null,
    /** 收到原保险合同保费取得的现金 */
    @JsonProperty("prem_fr_orig_contr") val premFrOrigContr: BigDecimal? = null,
    /** 保户储金净增加额 */
    @JsonProperty("n_incr_insured_dep") val nIncrInsuredDep: BigDecimal? = null,
    /** 收到再保业务现金净额 */
    @JsonProperty("n_reinsur_prem") val nReinsurPrem: BigDecimal? = null,
    /** 处置交易性金融资产净增加额 */
    @JsonProperty("n_incr_disp_tfa") val nIncrDispTfa: BigDecimal? = null,
    /** 收取利息和手续费净增加额 */
    @JsonProperty("ifc_cash_incr") val ifcCashIncr: BigDecimal? = null,
    /** 处置可供出售金融资产净增加额 */
    @JsonProperty("n_incr_disp_faas") val nIncrDispFaas: BigDecimal? = null,
    /** 拆入资金净增加额 */
    @JsonProperty("n_incr_loans_oth_bank") val nIncrLoansOthBank: BigDecimal? = null,
    /** 回购业务资金净增加额 */
    @JsonProperty("n_cap_incr_repur") val nCapIncrRepur: BigDecimal? = null,
    /** 收到其他与经营活动有关的现金 */
    @JsonProperty("c_fr_oth_operate_a") val cFrOthOperateA: BigDecimal? = null,
    /** 经营活动现金流入小计 */
    @JsonProperty("c_inf_fr_operate_a") val cInfFrOperateA: BigDecimal? = null,
    /** 购买商品、接受劳务支付的现金 */
    @JsonProperty("c_paid_goods_s") val cPaidGoodsS: BigDecimal? = null,
    /** 支付给职工以及为职工支付的现金 */
    @JsonProperty("c_paid_to_for_empl") val cPaidToForEmpl: BigDecimal? = null,
    /** 支付的各项税费 */
    @JsonProperty("c_paid_for_taxes") val cPaidForTaxes: BigDecimal? = null,
    /** 客户贷款及垫款净增加额 */
    @JsonProperty("n_incr_clt_loan_adv") val nIncrCltLoanAdv: BigDecimal? = null,
    /** 存放央行和同业款项净增加额 */
    @JsonProperty("n_incr_dep_cbob") val nIncrDepCbob: BigDecimal? = null,
    /** 支付原保险合同赔付款项的现金 */
    @JsonProperty("c_pay_claims_orig_inco") val cPayClaimsOrigInco: BigDecimal? = null,
    /** 支付手续费的现金 */
    @JsonProperty("pay_handling_chrg") val payHandlingChrg: BigDecimal? = null,
    /** 支付保单红利的现金 */
    @JsonProperty("pay_comm_insur_plcy") val payCommInsurPlcy: BigDecimal? = null,
    /** 支付其他与经营活动有关的现金 */
    @JsonProperty("oth_cash_pay_oper_act") val othCashPayOperAct: BigDecimal? = null,
    /** 经营活动现金流出小计 */
    @JsonProperty("st_cash_out_act") val stCashOutAct: BigDecimal? = null,
    /** 经营活动产生的现金流量净额 */
    @JsonProperty("n_cashflow_act") val nCashflowAct: BigDecimal? = null,
    /** 收到其他与投资活动有关的现金 */
    @JsonProperty("oth_recp_ral_inv_act") val othRecpRalInvAct: BigDecimal? = null,
    /** 收回投资收到的现金 */
    @JsonProperty("c_disp_withdrwl_invest") val cDispWithdrwlInvest: BigDecimal? = null,
    /** 取得投资收益收到的现金 */
    @JsonProperty("c_recp_return_invest") val cRecpReturnInvest: BigDecimal? = null,
    /** 处置固定资产、无形资产和其他长期资产收回的现金净额 */
    @JsonProperty("n_recp_disp_fiolta") val nRecpDispFiolta: BigDecimal? = null,
    /** 处置子公司及其他营业单位收到的现金净额 */
    @JsonProperty("n_recp_disp_sobu") val nRecpDispSobu: BigDecimal? = null,
    /** 投资活动现金流入小计 */
    @JsonProperty("stot_inflows_inv_act") val stotInflowsInvAct: BigDecimal? = null,
    /** 购建固定资产、无形资产和其他长期资产支付的现金 */
    @JsonProperty("c_pay_acq_const_fiolta") val cPayAcqConstFiolta: BigDecimal? = null,
    /** 投资支付的现金 */
    @JsonProperty("c_paid_invest") val cPaidInvest: BigDecimal? = null,
    /** 取得子公司及其他营业单位支付的现金净额 */
    @JsonProperty("n_disp_subs_oth_biz") val nDispSubsOthBiz: BigDecimal? = null,
    /** 支付其他与投资活动有关的现金 */
    @JsonProperty("oth_pay_ral_inv_act") val othPayRalInvAct: BigDecimal? = null,
    /** 质押贷款净增加额 */
    @JsonProperty("n_incr_pledge_loan") val nIncrPledgeLoan: BigDecimal? = null,
    /** 投资活动现金流出小计 */
    @JsonProperty("stot_out_inv_act") val stotOutInvAct: BigDecimal? = null,
    /** 投资活动产生的现金流量净额 */
    @JsonProperty("n_cashflow_inv_act") val nCashflowInvAct: BigDecimal? = null,
    /** 取得借款收到的现金 */
    @JsonProperty("c_recp_borrow") val cRecpBorrow: BigDecimal? = null,
    /** 发行债券收到的现金 */
    @JsonProperty("proc_issue_bonds") val procIssueBonds: BigDecimal? = null,
    /** 收到其他与筹资活动有关的现金 */
    @JsonProperty("oth_cash_recp_ral_fnc_act") val othCashRecpRalFncAct: BigDecimal? = null,
    /** 筹资活动现金流入小计 */
    @JsonProperty("stot_cash_in_fnc_act") val stotCashInFncAct: BigDecimal? = null,
    /** 企业自由现金流量 */
    @JsonProperty("free_cashflow") val freeCashflow: BigDecimal? = null,
    /** 偿还债务支付的现金 */
    @JsonProperty("c_prepay_amt_borr") val cPrepayAmtBorr: BigDecimal? = null,
    /** 分配股利、利润或偿付利息支付的现金 */
    @JsonProperty("c_pay_dist_dpcp_int_exp") val cPayDistDpcpIntExp: BigDecimal? = null,
    /** 其中:子公司支付给少数股东的股利、利润 */
    @JsonProperty("incl_dvd_profit_paid_sc_ms") val inclDvdProfitPaidScMs: BigDecimal? = null,
    /** 支付其他与筹资活动有关的现金 */
    @JsonProperty("oth_cashpay_ral_fnc_act") val othCashpayRalFncAct: BigDecimal? = null,
    /** 筹资活动现金流出小计 */
    @JsonProperty("stot_cashout_fnc_act") val stotCashoutFncAct: BigDecimal? = null,
    /** 筹资活动产生的现金流量净额 */
    @JsonProperty("n_cash_flows_fnc_act") val nCashFlowsFncAct: BigDecimal? = null,
    /** 汇率变动对现金的影响 */
    @JsonProperty("eff_fx_flu_cash") val effFxFluCash: BigDecimal? = null,
    /** 现金及现金等价物净增加额 */
    @JsonProperty("n_incr_cash_cash_equ") val nIncrCashCashEqu: BigDecimal? = null,
    /** 期初现金及现金等价物余额 */
    @JsonProperty("c_cash_equ_beg_period") val cCashEquBegPeriod: BigDecimal? = null,
    /** 期末现金及现金等价物余额 */
    @JsonProperty("c_cash_equ_end_period") val cCashEquEndPeriod: BigDecimal? = null,
    /** 吸收投资收到的现金 */
    @JsonProperty("c_recp_cap_contrib") val cRecpCapContrib: BigDecimal? = null,
    /** 其中:子公司吸收少数股东投资收到的现金 */
    @JsonProperty("incl_cash_rec_saims") val inclCashRecSaims: BigDecimal? = null,
    /** 未确认投资损失 */
    @JsonProperty("uncon_invest_loss") val unconInvestLoss: BigDecimal? = null,
    /** 加:资产减值准备 */
    @JsonProperty("prov_depr_assets") val provDeprAssets: BigDecimal? = null,
    /** 固定资产折旧、油气资产折耗、生产性生物资产折旧 */
    @JsonProperty("depr_fa_coga_dpba") val deprFaCogaDpba: BigDecimal? = null,
    /** 无形资产摊销 */
    @JsonProperty("amort_intang_assets") val amortIntangAssets: BigDecimal? = null,
    /** 长期待摊费用摊销 */
    @JsonProperty("lt_amort_deferred_exp") val ltAmortDeferredExp: BigDecimal? = null,
    /** 待摊费用减少 */
    @JsonProperty("decr_deferred_exp") val decrDeferredExp: BigDecimal? = null,
    /** 预提费用增加 */
    @JsonProperty("incr_acc_exp") val incrAccExp: BigDecimal? = null,
    /** 处置固定、无形资产和其他长期资产的损失 */
    @JsonProperty("loss_disp_fiolta") val lossDispFiolta: BigDecimal? = null,
    /** 固定资产报废损失 */
    @JsonProperty("loss_scr_fa") val lossScrFa: BigDecimal? = null,
    /** 公允价值变动损失 */
    @JsonProperty("loss_fv_chg") val lossFvChg: BigDecimal? = null,
    /** 投资损失 */
    @JsonProperty("invest_loss") val investLoss: BigDecimal? = null,
    /** 递延所得税资产减少 */
    @JsonProperty("decr_def_inc_tax_assets") val decrDefIncTaxAssets: BigDecimal? = null,
    /** 递延所得税负债增加 */
    @JsonProperty("incr_def_inc_tax_liab") val incrDefIncTaxLiab: BigDecimal? = null,
    /** 存货的减少 */
    @JsonProperty("decr_inventories") val decrInventories: BigDecimal? = null,
    /** 经营性应收项目的减少 */
    @JsonProperty("decr_oper_payable") val decrOperPayable: BigDecimal? = null,
    /** 经营性应付项目的增加 */
    @JsonProperty("incr_oper_payable") val incrOperPayable: BigDecimal? = null,
    /** 其他 */
    @JsonProperty("others") val others: BigDecimal? = null,
    /** 经营活动产生的现金流量净额(间接法) */
    @JsonProperty("im_net_cashflow_oper_act") val imNetCashflowOperAct: BigDecimal? = null,
    /** 债务转为资本 */
    @JsonProperty("conv_debt_into_cap") val convDebtIntoCap: BigDecimal? = null,
    /** 一年内到期的可转换公司债券 */
    @JsonProperty("conv_copbonds_due_within_1y") val convCopbondsDueWithin1y: BigDecimal? = null,
    /** 融资租入固定资产 */
    @JsonProperty("fa_fnc_leases") val faFncLeases: BigDecimal? = null,
    /** 现金及现金等价物净增加额(间接法) */
    @JsonProperty("im_n_incr_cash_equ") val imNIncrCashEqu: BigDecimal? = null,
    /** 拆出资金净增加额 */
    @JsonProperty("net_dism_capital_add") val netDismCapitalAdd: BigDecimal? = null,
    /** 代理买卖证券收到的现金净额(元) */
    @JsonProperty("net_cash_rece_sec") val netCashReceSec: BigDecimal? = null,
    /** 信用减值损失 */
    @JsonProperty("credit_impa_loss") val creditImpaLoss: BigDecimal? = null,
    /** 使用权资产折旧 */
    @JsonProperty("use_right_asset_dep") val useRightAssetDep: BigDecimal? = null,
    /** 其他资产减值损失 */
    @JsonProperty("oth_loss_asset") val othLossAsset: BigDecimal? = null,
    /** 现金的期末余额 */
    @JsonProperty("end_bal_cash") val endBalCash: BigDecimal? = null,
    /** 减:现金的期初余额 */
    @JsonProperty("beg_bal_cash") val begBalCash: BigDecimal? = null,
    /** 加:现金等价物的期末余额 */
    @JsonProperty("end_bal_cash_equ") val endBalCashEqu: BigDecimal? = null,
    /** 减:现金等价物的期初余额 */
    @JsonProperty("beg_bal_cash_equ") val begBalCashEqu: BigDecimal? = null,
    /** 更新标志(1最新） */
    @JsonProperty("update_flag") val updateFlag: String? = null
)

/**
 * data 层级：items 是报表记录；total 是上游返回条数；
 * truncated=true 表示触及 tushare 单次上限 10000 行，数据可能不完整（同步按单只股票拉全历史，实测不会触顶）。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AkshareCashflowStatementData(
    @JsonProperty("items") val items: List<AkshareCashflowStatementItem>? = null,
    @JsonProperty("total") val total: Int? = null,
    @JsonProperty("truncated") val truncated: Boolean? = null
)

data class AkshareCashflowStatementResponse(
    @JsonProperty("code") override val code: Int? = null,
    @JsonProperty("msg") override val msg: String? = null,
    @JsonProperty("data") val data: AkshareCashflowStatementData? = null
) : AkshareResponse
