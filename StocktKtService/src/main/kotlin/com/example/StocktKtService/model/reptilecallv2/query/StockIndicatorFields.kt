package com.example.StocktKtService.model.reptilecallv2.query

/**
 * 财务关键指标 v2 可查询字段白名单（对应表 stock_financial_indicator_v2 的 163 个上游指标列
 * + 2 个本地衍生指标列 fenhongtotal / fenhonglv）。
 *
 * 为什么必须有白名单：图表接口允许调用方用 metrics 指定要哪些指标，
 * SQL 是动态拼列名（`${col}`），不接受未登记的列名 —— 这既是防注入，也是防「传个不存在的字段就 500」。
 *
 * 名单与建表 SQL 的列清单一一对应（列名即 tushare fina_indicator 原生字段名，snake_case）；
 * 不包含 ts_code / ann_date / end_date（接口固定返回）和 id / update_flag / created_at / updated_at（非指标，不开放）。
 * 增删指标列时，这里、实体 [com.example.StocktKtService.mybatis.entity.reptilecallv2.StockFinancialIndicatorEntity]
 * 和建表 SQL 三处要同步改。
 */
object StockIndicatorFields {

    /** 全部可选指标字段（不可变集合，仅用于校验与文档） */
    val ALL: Set<String> = linkedSetOf(
        "eps",
        "dt_eps",
        "total_revenue_ps",
        "revenue_ps",
        "capital_rese_ps",
        "surplus_rese_ps",
        "undist_profit_ps",
        "bps",
        "ocfps",
        "retainedps",
        "cfps",
        "ebit_ps",
        "fcff_ps",
        "fcfe_ps",
        "diluted2_eps",
        "extra_item",
        "profit_dedt",
        "gross_margin",
        "current_ratio",
        "quick_ratio",
        "cash_ratio",
        "netdebt",
        "interestdebt",
        "current_exint",
        "noncurrent_exint",
        "tangible_asset",
        "working_capital",
        "networking_capital",
        "invest_capital",
        "retained_earnings",
        "debt_to_assets",
        "assets_to_eqt",
        "dp_assets_to_eqt",
        "currentdebt_to_debt",
        "longdeb_to_debt",
        "debt_to_eqt",
        "eqt_to_debt",
        "eqt_to_interestdebt",
        "eqt_to_talcapital",
        "int_to_talcap",
        "tangibleasset_to_debt",
        "tangasset_to_intdebt",
        "tangibleasset_to_netdebt",
        "tbassets_to_totalassets",
        "ocf_to_debt",
        "ocf_to_shortdebt",
        "ocf_to_interestdebt",
        "ocf_to_netdebt",
        "ebit_to_interest",
        "longdebt_to_workingcapital",
        "ebitda_to_debt",
        "cash_to_liqdebt",
        "cash_to_liqdebt_withinterest",
        "op_to_liqdebt",
        "op_to_debt",
        "inv_turn",
        "invturn_days",
        "ar_turn",
        "arturn_days",
        "ca_turn",
        "fa_turn",
        "total_fa_trun",
        "assets_turn",
        "turn_days",
        "op_income",
        "valuechange_income",
        "interst_income",
        "daa",
        "ebit",
        "ebitda",
        "fcff",
        "fcfe",
        "fixed_assets",
        "rd_exp",
        "netprofit_margin",
        "grossprofit_margin",
        "cogs_of_sales",
        "expense_of_sales",
        "profit_to_gr",
        "saleexp_to_gr",
        "adminexp_of_gr",
        "finaexp_of_gr",
        "impai_ttm",
        "gc_of_gr",
        "op_of_gr",
        "ebit_of_gr",
        "profit_to_op",
        "profit_prefin_exp",
        "non_op_profit",
        "op_to_ebt",
        "nop_to_ebt",
        "ocf_to_profit",
        "opincome_of_ebt",
        "investincome_of_ebt",
        "n_op_profit_of_ebt",
        "tax_to_ebt",
        "dtprofit_to_profit",
        "salescash_to_or",
        "ocf_to_or",
        "ocf_to_opincome",
        "capitalized_to_da",
        "roe",
        "roe_waa",
        "roe_dt",
        "roa",
        "npta",
        "roic",
        "roe_yearly",
        "roa2_yearly",
        "roa_yearly",
        "roa_dp",
        "roic_yearly",
        "roe_avg",
        "ca_to_assets",
        "nca_to_assets",
        "q_opincome",
        "q_investincome",
        "q_dtprofit",
        "q_eps",
        "q_netprofit_margin",
        "q_gsprofit_margin",
        "q_exp_to_sales",
        "q_profit_to_gr",
        "q_saleexp_to_gr",
        "q_adminexp_to_gr",
        "q_finaexp_to_gr",
        "q_impair_to_gr_ttm",
        "q_gc_to_gr",
        "q_op_to_gr",
        "q_roe",
        "q_dt_roe",
        "q_npta",
        "q_opincome_to_ebt",
        "q_investincome_to_ebt",
        "q_dtprofit_to_profit",
        "q_salescash_to_or",
        "q_ocf_to_sales",
        "q_ocf_to_or",
        "basic_eps_yoy",
        "dt_eps_yoy",
        "cfps_yoy",
        "op_yoy",
        "ebt_yoy",
        "netprofit_yoy",
        "dt_netprofit_yoy",
        "ocf_yoy",
        "roe_yoy",
        "bps_yoy",
        "assets_yoy",
        "eqt_yoy",
        "tr_yoy",
        "or_yoy",
        "equity_yoy",
        "q_gr_yoy",
        "q_gr_qoq",
        "q_sales_yoy",
        "q_sales_qoq",
        "q_op_yoy",
        "q_op_qoq",
        "q_profit_yoy",
        "q_profit_qoq",
        "q_netprofit_yoy",
        "q_netprofit_qoq",
        // 本地衍生指标（衍生指标同步任务写入，非 tushare 字段）
        "fenhongtotal",
        "fenhonglv",
    )

    /** 图表接口不传 metrics 时的默认指标：每股收益、净资产收益率、归母净利润同比、资产负债率 */
    val DEFAULT_METRICS: List<String> = listOf("eps", "roe", "netprofit_yoy", "debt_to_assets")

    /**
     * 图表接口额外支持的「三大报表关联 + 衍生」字段（指标表里没有绝对额，需关联利润表 / 现金流量表）。
     *
     * 取数口径：利润表 stock_income_statement_v2、现金流量表 stock_cashflow_statement_v2，
     * 固定按 report_type = '1'（合并报表，累计口径）且 (ts_code, end_date) 与指标行对齐。
     *  - n_income_attr_p：归母净利润（利润表）
     *  - n_income：净利润（利润表，净现比的分母）
     *  - total_revenue：营业总收入（利润表）
     *  - n_cashflow_act：经营活动现金流净额（现金流量表）
     *  - ocf_to_n_income：净现比 = 经营活动现金流净额 / 净利润（现金流量表 + 利润表联合计算，单位「倍」）
     */
    val STATEMENT_METRICS: Set<String> = linkedSetOf(
        "n_income_attr_p",
        "n_income",
        "total_revenue",
        "n_cashflow_act",
        "ocf_to_n_income",
    )

    /**
     * 图表接口额外支持的「股东人数」字段（指标表没有，从股东人数表取）。
     *
     * 取数口径：stock_shareholder_total_v2，按 (ts_code, end_date) 与指标行对齐；
     *  - holder_num：股东户数（户）
     */
    val SHAREHOLDER_METRICS: Set<String> = linkedSetOf(
        "holder_num",
    )

    /** 图表接口允许通过 metrics 传入的全部字段：指标表列 + 报表关联/衍生字段 + 股东人数 */
    val CHART_ALLOWED: Set<String> = ALL + STATEMENT_METRICS + SHAREHOLDER_METRICS
}
