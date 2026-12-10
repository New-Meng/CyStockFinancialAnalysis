"""v2 股票接口数据模型（tushare 数据源）。"""

from pydantic import BaseModel, Field


class StockBasicItem(BaseModel):
    """tushare stock_basic 单条股票基础信息记录。

    字段名沿用 tushare 原生英文列名（无需再做中文列名映射）；中文含义见各字段 description。
    注意：
      - list_date / delist_date 是 tushare 返回的 "YYYYMMDD" 字符串，因此用 str 而非 date。
      - 文档中标注 N 的字段（地域、行业、全称等）可能为空，故声明为可选。
    """

    ts_code: str = Field(description="TS 代码。", examples=["600519.SH"])
    symbol: str = Field(description="股票代码（不带交易所后缀）。", examples=["600519"])
    name: str = Field(description="股票名称。", examples=["贵州茅台"])
    area: str | None = Field(default=None, description="地域。", examples=["贵州"])
    industry: str | None = Field(default=None, description="所属行业。", examples=["白酒"])
    fullname: str | None = Field(default=None, description="股票全称。")
    enname: str | None = Field(default=None, description="英文全称。")
    cnspell: str | None = Field(default=None, description="拼音缩写。", examples=["GZMT"])
    market: str | None = Field(
        default=None, description="市场类型：主板/创业板/科创板/CDR。", examples=["主板"]
    )
    exchange: str | None = Field(
        default=None, description="交易所代码：SSE 上交所 / SZSE 深交所 / BSE 北交所。"
    )
    curr_type: str | None = Field(default=None, description="交易货币。", examples=["CNY"])
    list_status: str | None = Field(
        default=None,
        description="上市状态：L 上市 / D 退市 / G 过会未交易 / P 暂停上市 / UN 未上市。",
        examples=["L"],
    )
    list_date: str | None = Field(
        default=None, description="上市日期，格式 YYYYMMDD。", examples=["20010827"]
    )
    delist_date: str | None = Field(default=None, description="退市日期，格式 YYYYMMDD。")
    is_hs: str | None = Field(
        default=None, description="是否沪深港通标的：N 否 / H 沪股通 / S 深股通。"
    )
    act_name: str | None = Field(default=None, description="实控人名称。")
    act_ent_type: str | None = Field(default=None, description="实控人企业性质。")


class StockListData(BaseModel):
    items: list[StockBasicItem] = Field(description="股票基础信息记录列表。")
    total: int = Field(description="总记录数。", examples=[5000])


class StockListResponse(BaseModel):
    code: int = Field(description="业务状态码，0 表示成功。", examples=[0])
    msg: str = Field(description="接口处理结果说明。", examples=["获取股票列表成功"])
    data: StockListData = Field(description="股票列表数据主体。")


class StockIndicatorItem(BaseModel):
    """tushare fina_indicator 单条财务指标记录（一行 = 一只股票的一个报告期）。

    说明：
      - 全市场口径下 ts_code 是区分记录的关键字段，建议 fields 里不要排除它；
        单只股票口径下 ts_code 由入参指定，每行都是同一只股票。
      - 字段名沿用 tushare 原生英文列名（无需中文列名映射）；中文含义见各字段 description。
      - ann_date / end_date 是 tushare 返回的 "YYYYMMDD" 字符串，因此用 str 而非 date。
      - 文档中标注 N（非必显示）的字段经常为空，统一声明为可选。
      - 传了 fields 参数时，连 ts_code / ann_date / end_date 都可能不被返回，故也声明为可选。
      - tushare 后续新增的字段通过 extra="allow" 原样透传，不会被静默丢弃。
    """

    # 允许 tushare 新增的列透传，避免字段升级后数据被模型过滤掉
    model_config = {"extra": "allow"}

    ts_code: str | None = Field(
        default=None, description="TS 代码。", examples=["600519.SH"]
    )
    ann_date: str | None = Field(
        default=None, description="公告日期，格式 YYYYMMDD。", examples=["20251031"]
    )
    end_date: str | None = Field(
        default=None, description="报告期，格式 YYYYMMDD。", examples=["20250930"]
    )

    # —— 每股指标 ——
    eps: float | None = Field(default=None, description="基本每股收益。")
    dt_eps: float | None = Field(default=None, description="稀释每股收益。")
    total_revenue_ps: float | None = Field(default=None, description="每股营业总收入。")
    revenue_ps: float | None = Field(default=None, description="每股营业收入。")
    capital_rese_ps: float | None = Field(default=None, description="每股资本公积。")
    surplus_rese_ps: float | None = Field(default=None, description="每股盈余公积。")
    undist_profit_ps: float | None = Field(default=None, description="每股未分配利润。")
    bps: float | None = Field(default=None, description="每股净资产。")
    ocfps: float | None = Field(default=None, description="每股经营活动产生的现金流量净额。")
    retainedps: float | None = Field(default=None, description="每股留存收益。")
    cfps: float | None = Field(default=None, description="每股现金流量净额。")
    ebit_ps: float | None = Field(default=None, description="每股息税前利润。")
    fcff_ps: float | None = Field(default=None, description="每股企业自由现金流量。")
    fcfe_ps: float | None = Field(default=None, description="每股股东自由现金流量。")
    diluted2_eps: float | None = Field(default=None, description="期末摊薄每股收益。")
    extra_item: float | None = Field(default=None, description="非经常性损益。")
    profit_dedt: float | None = Field(default=None, description="扣除非经常性损益后的净利润。")
    gross_margin: float | None = Field(default=None, description="毛利。")

    # —— 偿债能力 / 资本结构 ——
    current_ratio: float | None = Field(default=None, description="流动比率。")
    quick_ratio: float | None = Field(default=None, description="速动比率。")
    cash_ratio: float | None = Field(default=None, description="保守速动比率。")
    netdebt: float | None = Field(default=None, description="净债务。")
    interestdebt: float | None = Field(default=None, description="带息债务。")
    current_exint: float | None = Field(default=None, description="无息流动负债。")
    noncurrent_exint: float | None = Field(default=None, description="无息非流动负债。")
    tangible_asset: float | None = Field(default=None, description="有形资产。")
    working_capital: float | None = Field(default=None, description="营运资金。")
    networking_capital: float | None = Field(default=None, description="营运流动资本。")
    invest_capital: float | None = Field(default=None, description="全部投入资本。")
    retained_earnings: float | None = Field(default=None, description="留存收益。")
    debt_to_assets: float | None = Field(default=None, description="资产负债率。")
    assets_to_eqt: float | None = Field(default=None, description="权益乘数。")
    dp_assets_to_eqt: float | None = Field(default=None, description="权益乘数（杜邦分析）。")
    currentdebt_to_debt: float | None = Field(default=None, description="流动负债/负债合计。")
    longdeb_to_debt: float | None = Field(default=None, description="非流动负债/负债合计。")
    debt_to_eqt: float | None = Field(default=None, description="产权比率。")
    eqt_to_debt: float | None = Field(
        default=None, description="归属于母公司的股东权益/负债合计。"
    )
    eqt_to_interestdebt: float | None = Field(
        default=None, description="归属于母公司的股东权益/带息债务。"
    )
    eqt_to_talcapital: float | None = Field(
        default=None, description="归属于母公司的股东权益/全部投入资本。"
    )
    int_to_talcap: float | None = Field(default=None, description="带息债务/全部投入资本。")
    tangibleasset_to_debt: float | None = Field(default=None, description="有形资产/负债合计。")
    tangasset_to_intdebt: float | None = Field(default=None, description="有形资产/带息债务。")
    tangibleasset_to_netdebt: float | None = Field(default=None, description="有形资产/净债务。")
    tbassets_to_totalassets: float | None = Field(default=None, description="有形资产/总资产。")
    ocf_to_debt: float | None = Field(
        default=None, description="经营活动现金流量净额/负债合计。"
    )
    ocf_to_shortdebt: float | None = Field(
        default=None, description="经营活动现金流量净额/流动负债。"
    )
    ocf_to_interestdebt: float | None = Field(
        default=None, description="经营活动现金流量净额/带息债务。"
    )
    ocf_to_netdebt: float | None = Field(
        default=None, description="经营活动现金流量净额/净债务。"
    )
    ebit_to_interest: float | None = Field(default=None, description="已获利息倍数（EBIT/利息费用）。")
    longdebt_to_workingcapital: float | None = Field(
        default=None, description="长期债务与营运资金比率。"
    )
    ebitda_to_debt: float | None = Field(
        default=None, description="息税折旧摊销前利润/负债合计。"
    )
    cash_to_liqdebt: float | None = Field(default=None, description="货币资金/流动负债。")
    cash_to_liqdebt_withinterest: float | None = Field(
        default=None, description="货币资金/带息流动负债。"
    )
    op_to_liqdebt: float | None = Field(default=None, description="营业利润/流动负债。")
    op_to_debt: float | None = Field(default=None, description="营业利润/负债合计。")

    # —— 营运能力 ——
    inv_turn: float | None = Field(default=None, description="存货周转率。")
    invturn_days: float | None = Field(default=None, description="存货周转天数。")
    ar_turn: float | None = Field(default=None, description="应收账款周转率。")
    arturn_days: float | None = Field(default=None, description="应收账款周转天数。")
    ca_turn: float | None = Field(default=None, description="流动资产周转率。")
    fa_turn: float | None = Field(default=None, description="固定资产周转率。")
    total_fa_trun: float | None = Field(default=None, description="固定资产合计周转率。")
    assets_turn: float | None = Field(default=None, description="总资产周转率。")
    turn_days: float | None = Field(default=None, description="营业周期。")

    # —— 利润与现金流构成 ——
    op_income: float | None = Field(default=None, description="经营活动净收益。")
    valuechange_income: float | None = Field(default=None, description="价值变动净收益。")
    interst_income: float | None = Field(default=None, description="利息费用。")
    daa: float | None = Field(default=None, description="折旧与摊销。")
    ebit: float | None = Field(default=None, description="息税前利润。")
    ebitda: float | None = Field(default=None, description="息税折旧摊销前利润。")
    fcff: float | None = Field(default=None, description="企业自由现金流量。")
    fcfe: float | None = Field(default=None, description="股权自由现金流量。")
    fixed_assets: float | None = Field(default=None, description="固定资产合计。")
    rd_exp: float | None = Field(default=None, description="研发投入合计。")

    # —— 利润率（占营业总收入比重） ——
    netprofit_margin: float | None = Field(default=None, description="销售净利率。")
    grossprofit_margin: float | None = Field(default=None, description="销售毛利率。")
    cogs_of_sales: float | None = Field(default=None, description="销售成本率。")
    expense_of_sales: float | None = Field(default=None, description="销售期间费用率。")
    profit_to_gr: float | None = Field(default=None, description="净利润/营业总收入。")
    saleexp_to_gr: float | None = Field(default=None, description="销售费用/营业总收入。")
    adminexp_of_gr: float | None = Field(default=None, description="管理费用/营业总收入。")
    finaexp_of_gr: float | None = Field(default=None, description="财务费用/营业总收入。")
    impai_ttm: float | None = Field(default=None, description="资产减值损失/营业总收入。")
    gc_of_gr: float | None = Field(default=None, description="营业总成本/营业总收入。")
    op_of_gr: float | None = Field(default=None, description="营业利润/营业总收入。")
    ebit_of_gr: float | None = Field(default=None, description="息税前利润/营业总收入。")
    profit_to_op: float | None = Field(default=None, description="利润总额/营业收入。")
    profit_prefin_exp: float | None = Field(default=None, description="扣除财务费用前营业利润。")
    non_op_profit: float | None = Field(default=None, description="非营业利润。")
    op_to_ebt: float | None = Field(default=None, description="营业利润/利润总额。")
    nop_to_ebt: float | None = Field(default=None, description="非营业利润/利润总额。")
    ocf_to_profit: float | None = Field(
        default=None, description="经营活动现金流量净额/营业利润。"
    )
    opincome_of_ebt: float | None = Field(default=None, description="经营活动净收益/利润总额。")
    investincome_of_ebt: float | None = Field(default=None, description="价值变动净收益/利润总额。")
    n_op_profit_of_ebt: float | None = Field(default=None, description="营业外收支净额/利润总额。")
    tax_to_ebt: float | None = Field(default=None, description="所得税/利润总额。")
    dtprofit_to_profit: float | None = Field(
        default=None, description="扣除非经常性损益后的净利润/净利润。"
    )
    salescash_to_or: float | None = Field(
        default=None, description="销售商品提供劳务收到的现金/营业收入。"
    )
    ocf_to_or: float | None = Field(
        default=None, description="经营活动现金流量净额/营业收入。"
    )
    ocf_to_opincome: float | None = Field(
        default=None, description="经营活动现金流量净额/经营活动净收益。"
    )
    capitalized_to_da: float | None = Field(default=None, description="资本支出/折旧和摊销。")

    # —— 回报率 ——
    roe: float | None = Field(default=None, description="净资产收益率。")
    roe_waa: float | None = Field(default=None, description="加权平均净资产收益率。")
    roe_dt: float | None = Field(default=None, description="扣除非经常性损益后的净资产收益率。")
    roa: float | None = Field(default=None, description="总资产报酬率。")
    npta: float | None = Field(default=None, description="总资产净利润。")
    roic: float | None = Field(default=None, description="投入资本回报率。")
    roe_yearly: float | None = Field(default=None, description="年化净资产收益率。")
    roa2_yearly: float | None = Field(default=None, description="年化总资产报酬率。")
    roa_yearly: float | None = Field(default=None, description="年化总资产净利率。")
    roa_dp: float | None = Field(default=None, description="总资产净利率（杜邦分析）。")
    roic_yearly: float | None = Field(default=None, description="年化投入资本回报率。")
    roe_avg: float | None = Field(default=None, description="平均净资产收益率（增发条件）。")

    # —— 资产结构 ——
    ca_to_assets: float | None = Field(default=None, description="流动资产/总资产。")
    nca_to_assets: float | None = Field(default=None, description="非流动资产/总资产。")

    # —— 单季度指标 ——
    q_opincome: float | None = Field(default=None, description="经营活动单季度净收益。")
    q_investincome: float | None = Field(default=None, description="价值变动单季度净收益。")
    q_dtprofit: float | None = Field(default=None, description="扣非后单季度净利润。")
    q_eps: float | None = Field(default=None, description="每股收益（单季度）。")
    q_netprofit_margin: float | None = Field(default=None, description="销售净利率（单季度）。")
    q_gsprofit_margin: float | None = Field(default=None, description="销售毛利率（单季度）。")
    q_exp_to_sales: float | None = Field(default=None, description="销售期间费用率（单季度）。")
    q_profit_to_gr: float | None = Field(default=None, description="净利润/营业总收入（单季度）。")
    q_saleexp_to_gr: float | None = Field(default=None, description="销售费用/营业总收入（单季度）。")
    q_adminexp_to_gr: float | None = Field(default=None, description="管理费用/营业总收入（单季度）。")
    q_finaexp_to_gr: float | None = Field(default=None, description="财务费用/营业总收入（单季度）。")
    q_impair_to_gr_ttm: float | None = Field(
        default=None, description="资产减值损失/营业总收入（单季度）。"
    )
    q_gc_to_gr: float | None = Field(default=None, description="营业总成本/营业总收入（单季度）。")
    q_op_to_gr: float | None = Field(default=None, description="营业利润/营业总收入（单季度）。")
    q_roe: float | None = Field(default=None, description="净资产收益率（单季度）。")
    q_dt_roe: float | None = Field(default=None, description="扣非净资产收益率（单季度）。")
    q_npta: float | None = Field(default=None, description="总资产净利润（单季度）。")
    q_opincome_to_ebt: float | None = Field(default=None, description="经营活动净收益/利润总额（单季度）。")
    q_investincome_to_ebt: float | None = Field(default=None, description="价值变动净收益/利润总额（单季度）。")
    q_dtprofit_to_profit: float | None = Field(default=None, description="扣非净利润/净利润（单季度）。")
    q_salescash_to_or: float | None = Field(
        default=None, description="销售商品提供劳务收到的现金/营业收入（单季度）。"
    )
    q_ocf_to_sales: float | None = Field(default=None, description="经营现金流/营业收入（单季度）。")
    q_ocf_to_or: float | None = Field(default=None, description="经营现金流/经营活动净收益（单季度）。")

    # —— 同比增长率（%） ——
    basic_eps_yoy: float | None = Field(default=None, description="基本每股收益同比增长率（%）。")
    dt_eps_yoy: float | None = Field(default=None, description="稀释每股收益同比增长率（%）。")
    cfps_yoy: float | None = Field(default=None, description="每股经营现金流同比增长率（%）。")
    op_yoy: float | None = Field(default=None, description="营业利润同比增长率（%）。")
    ebt_yoy: float | None = Field(default=None, description="利润总额同比增长率（%）。")
    netprofit_yoy: float | None = Field(default=None, description="归母净利润同比增长率（%）。")
    dt_netprofit_yoy: float | None = Field(default=None, description="扣非归母净利润同比增长率（%）。")
    ocf_yoy: float | None = Field(default=None, description="经营现金流同比增长率（%）。")
    roe_yoy: float | None = Field(default=None, description="净资产收益率（摊薄）同比增长率（%）。")
    bps_yoy: float | None = Field(default=None, description="每股净资产相对年初增长率（%）。")
    assets_yoy: float | None = Field(default=None, description="资产总计相对年初增长率（%）。")
    eqt_yoy: float | None = Field(default=None, description="归母股东权益相对年初增长率（%）。")
    tr_yoy: float | None = Field(default=None, description="营业总收入同比增长率（%）。")
    or_yoy: float | None = Field(default=None, description="营业收入同比增长率（%）。")
    equity_yoy: float | None = Field(default=None, description="净资产同比增长率（%）。")
    q_gr_yoy: float | None = Field(default=None, description="营业总收入同比增长率（%，单季度）。")
    q_gr_qoq: float | None = Field(default=None, description="营业总收入环比增长率（%，单季度）。")
    q_sales_yoy: float | None = Field(default=None, description="营业收入同比增长率（%，单季度）。")
    q_sales_qoq: float | None = Field(default=None, description="营业收入环比增长率（%，单季度）。")
    q_op_yoy: float | None = Field(default=None, description="营业利润同比增长率（%，单季度）。")
    q_op_qoq: float | None = Field(default=None, description="营业利润环比增长率（%，单季度）。")
    q_profit_yoy: float | None = Field(default=None, description="净利润同比增长率（%，单季度）。")
    q_profit_qoq: float | None = Field(default=None, description="净利润环比增长率（%，单季度）。")
    q_netprofit_yoy: float | None = Field(default=None, description="归母净利润同比增长率（%，单季度）。")
    q_netprofit_qoq: float | None = Field(default=None, description="归母净利润环比增长率（%，单季度）。")

    # —— 其他 ——
    update_flag: str | None = Field(default=None, description="更新标识。")


class StockIndicatorData(BaseModel):
    ts_code: str | None = Field(
        default=None,
        description="本次查询指定的股票代码（仅当入参传了 ts_code 时回显）；不传表示全市场口径。",
        examples=["600519.SH"],
    )
    items: list[StockIndicatorItem] = Field(
        description=(
            "关键指标记录列表：一行 = 一只股票的一个报告期。"
            "全市场口径下同一报告期会有多只股票，按 ts_code 区分。"
        )
    )
    total: int = Field(description="记录数（含全市场多只股票）。", examples=[7175])
    truncated: bool = Field(
        default=False,
        description=(
            "返回行数是否触及 tushare 单次上限 12000。为 true 说明数据可能不完整，"
            "应拆成单期查询（period）分批取。"
        ),
    )


class StockIndicatorResponse(BaseModel):
    code: int = Field(description="业务状态码，0 表示成功。", examples=[0])
    msg: str = Field(description="接口处理结果说明。", examples=["获取关键指标成功"])
    data: StockIndicatorData = Field(description="财务关键指标数据主体。")


class ShareOutBonusItem(BaseModel):
    """tushare dividend 单条分红送股记录（一行 = 一只股票某分红年度的某条进度记录）。

    说明：
      - 同一 end_date（分红年度）通常有多条 div_proc 记录：预披露 / 预案 / 股东大会通过 / 实施，
        要取最终方案应该筛 div_proc='实施'。
      - 日期字段都是 tushare 的 "YYYYMMDD" 文本；方案还没走到该节点时为空。
      - base_date / base_share 是文档标 N（默认不显示）的字段，本接口没有 fields 入参，
        所以通常为 null，保留定义是为了兼容 tushare 返回这两列的场景。
      - 字段名沿用 tushare 原生英文列名，中文含义见各字段 description。
    """

    # 允许 tushare 新增的列透传，避免字段升级后数据被模型过滤掉
    model_config = {"extra": "allow"}

    ts_code: str | None = Field(default=None, description="TS 代码。", examples=["600519.SH"])
    end_date: str | None = Field(
        default=None, description="分红年度，格式 YYYYMMDD。", examples=["20251231"]
    )
    ann_date: str | None = Field(
        default=None, description="公告日（预案、决案），格式 YYYYMMDD。", examples=["20260328"]
    )
    div_proc: str | None = Field(
        default=None,
        description="实施进度：预披露 / 预案 / 股东大会通过 / 实施。",
        examples=["实施"],
    )
    stk_div: float | None = Field(default=None, description="每股送转（送股 + 转增合计）。")
    stk_bo_rate: float | None = Field(default=None, description="每股送股比例（股）。")
    stk_co_rate: float | None = Field(default=None, description="每股转增比例（股）。")
    cash_div: float | None = Field(default=None, description="每股分红（税后，元）。")
    cash_div_tax: float | None = Field(default=None, description="每股分红（税前，元）。")
    record_date: str | None = Field(
        default=None, description="股权登记日，格式 YYYYMMDD。", examples=["20260619"]
    )
    ex_date: str | None = Field(
        default=None, description="除权除息日，格式 YYYYMMDD。", examples=["20260622"]
    )
    pay_date: str | None = Field(
        default=None, description="派息日，格式 YYYYMMDD。", examples=["20260622"]
    )
    div_listdate: str | None = Field(
        default=None, description="红股上市日，格式 YYYYMMDD。", examples=["20260623"]
    )
    imp_ann_date: str | None = Field(
        default=None, description="实施公告日，格式 YYYYMMDD。", examples=["20260613"]
    )
    base_date: str | None = Field(
        default=None, description="基准日，格式 YYYYMMDD（文档标 N，默认不返回）。"
    )
    base_share: float | None = Field(
        default=None, description="基准股本（万股）（文档标 N，默认不返回）。"
    )


class ShareOutBonusData(BaseModel):
    items: list[ShareOutBonusItem] = Field(
        description="分红送股记录列表：一行 = 一只股票某分红年度的某条进度记录。"
    )
    total: int = Field(description="记录数。", examples=[90])
    truncated: bool = Field(
        default=False,
        description=(
            "返回行数是否触及 tushare 单次上限 3000。为 true 说明数据可能不完整，"
            "应缩小查询范围（加 ts_code 或具体公告日/登记日）后分批取。"
        ),
    )


class ShareOutBonusResponse(BaseModel):
    code: int = Field(description="业务状态码，0 表示成功。", examples=[0])
    msg: str = Field(description="接口处理结果说明。", examples=["获取分红送股数据成功"])
    data: ShareOutBonusData = Field(description="分红送股数据主体。")


class StockPriceItem(BaseModel):
    """tushare daily_basic 单条每日指标（一行 = 一只股票的一个交易日）。

    说明：
      - 这个接口给的是**每日指标**（收盘价 + 换手/量比 + 估值 + 股本/市值），
        不是日线的开高低收与成交量额；要那些字段请用 daily。
      - 单位全部沿用 tushare 原始口径，不做换算：股本与市值是**万股 / 万元**，
        不是股 / 元；比例类字段是百分数（%），不是小数。
      - 亏损股的 `pe` / `pe_ttm` 为空（不是 0），所以无条件声明为可选。
      - 字段名沿用 tushare 原生英文列名，中文含义见各字段 description。
    """

    # 允许 tushare 新增的列透传，避免字段升级后数据被模型过滤掉
    model_config = {"extra": "allow"}

    ts_code: str | None = Field(default=None, description="TS 股票代码。", examples=["600519.SH"])
    trade_date: str | None = Field(
        default=None, description="交易日期，格式 YYYYMMDD。", examples=["20261209"]
    )
    close: float | None = Field(default=None, description="当日收盘价（元）。")

    # —— 换手与量比 ——
    turnover_rate: float | None = Field(
        default=None, description="换手率（%）：成交量 / 无限售流通股数。"
    )
    turnover_rate_f: float | None = Field(
        default=None, description="换手率（%，自由流通股）：成交量 / 自由流通股数。"
    )
    volume_ratio: float | None = Field(default=None, description="量比（VOL / MA）。")

    # —— 估值 ——
    pe: float | None = Field(default=None, description="市盈率（总市值 / 净利润），亏损的为空。")
    pe_ttm: float | None = Field(default=None, description="市盈率（TTM），亏损的为空。")
    pb: float | None = Field(
        default=None, description="市净率（总市值 / (净资产 - 其他权益工具)）。"
    )
    ps: float | None = Field(default=None, description="市销率（总市值 / 营业收入，最新年报）。")
    ps_ttm: float | None = Field(default=None, description="市销率（TTM）。")
    dv_ratio: float | None = Field(
        default=None, description="股息率（%），除息日发生在去年期间的派现。"
    )
    dv_ttm: float | None = Field(
        default=None,
        description="股息率（TTM，%），除息日在近 12 个月且分红报告期在 12 个月以内的派现。",
    )

    # —— 股本与市值（单位：万股 / 万元） ——
    total_share: float | None = Field(default=None, description="总股本（万股）。")
    float_share: float | None = Field(default=None, description="流通股本（万股）。")
    free_share: float | None = Field(default=None, description="自由流通股本（万股）。")
    total_mv: float | None = Field(default=None, description="总市值（万元）。")
    circ_mv: float | None = Field(default=None, description="流通市值（万元）。")


class StockPriceData(BaseModel):
    items: list[StockPriceItem] = Field(
        description="每日指标记录列表：一行 = 一只股票的一个交易日。"
    )
    total: int = Field(description="记录数。", examples=[5580])
    truncated: bool = Field(
        default=False,
        description=(
            "返回行数是否触及 tushare 单次上限 6000。为 true 说明数据可能不完整，"
            "应缩小查询范围（按 trade_date 单日同步）后分批取。"
        ),
    )


class StockPriceResponse(BaseModel):
    code: int = Field(description="业务状态码，0 表示成功。", examples=[0])
    msg: str = Field(description="接口处理结果说明。", examples=["获取每日指标成功"])
    data: StockPriceData = Field(description="每日指标数据主体。")


class ShareholderTotalItem(BaseModel):
    """tushare stk_holdernumber 单条记录（一行 = 一只股票一个报告期末的股东户数）。

    说明：
      - `end_date` 是**截止日期**（报告期末，如 20260930），`ann_date` 是公告日期；
        同一只股票按报告期倒序排列，一行就是一期。
      - `holder_num` 是股东户数（人/户），tushare 偶尔会给空值，故声明为可选。
      - 字段名沿用 tushare 原生英文列名，中文含义见各字段 description。
    """

    # 允许 tushare 新增的列透传，避免字段升级后数据被模型过滤掉
    model_config = {"extra": "allow"}

    ts_code: str | None = Field(default=None, description="TS 股票代码。", examples=["600519.SH"])
    ann_date: str | None = Field(
        default=None, description="公告日期，格式 YYYYMMDD。", examples=["20261031"]
    )
    end_date: str | None = Field(
        default=None, description="截止日期（报告期末），格式 YYYYMMDD。", examples=["20260930"]
    )
    holder_num: int | None = Field(default=None, description="股东户数。", examples=[278364])


class ShareholderTotalData(BaseModel):
    items: list[ShareholderTotalItem] = Field(
        description="股东户数记录列表：一行 = 一只股票的一个报告期末。"
    )
    total: int = Field(description="记录数。", examples=[108])
    truncated: bool = Field(
        default=False,
        description=(
            "返回行数是否触及 tushare 单次上限 5500（实测值）。为 true 说明数据可能不完整，"
            "应缩小公告日区间或改用 ts_code / enddate 精确定位后分批取。"
        ),
    )


class ShareholderTotalResponse(BaseModel):
    code: int = Field(description="业务状态码，0 表示成功。", examples=[0])
    msg: str = Field(description="接口处理结果说明。", examples=["获取股东户数成功"])
    data: ShareholderTotalData = Field(description="股东户数数据主体。")
