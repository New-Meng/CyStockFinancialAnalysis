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


class DailyPriceItem(BaseModel):
    """tushare daily 单条历史日线（一行 = 一只股票的一个交易日）。

    字段名沿用 tushare 原生英文名，单位沿用原始口径：
    成交量 `vol` 为手、成交额 `amount` 为千元；盘后成交量/额同理。
    """

    # 允许 tushare 新增的列透传，避免字段升级后数据被模型过滤掉
    model_config = {"extra": "allow"}

    ts_code: str | None = Field(default=None, description="股票代码。", examples=["600519.SH"])
    trade_date: str | None = Field(
        default=None, description="交易日期，格式 YYYYMMDD。", examples=["20261209"]
    )
    open: float | None = Field(default=None, description="开盘价（元）。")
    high: float | None = Field(default=None, description="最高价（元）。")
    low: float | None = Field(default=None, description="最低价（元）。")
    close: float | None = Field(default=None, description="收盘价（元）。")
    pre_close: float | None = Field(default=None, description="昨收价【除权价】。")
    change: float | None = Field(default=None, description="涨跌额（元）。")
    pct_chg: float | None = Field(
        default=None,
        description="涨跌幅（%）：基于除权后的昨收计算，（今收-除权昨收）/除权昨收。",
    )
    vol: float | None = Field(default=None, description="成交量（手，不包含盘后的成交量）。")
    amount: float | None = Field(default=None, description="成交额（千元，不包含盘后成交额）。")
    ah_vol: float | None = Field(
        default=None,
        description="盘后成交量（手）。tushare 默认不返回，本接口已通过 fields 显式请求。",
    )
    ah_amount: float | None = Field(
        default=None,
        description="盘后成交额（千元）。tushare 默认不返回，本接口已通过 fields 显式请求。",
    )


class DailyPriceData(BaseModel):
    items: list[DailyPriceItem] = Field(
        description="历史日线记录列表：一行 = 一只股票的一个交易日。"
    )
    total: int = Field(description="记录数。", examples=[2800])
    truncated: bool = Field(
        default=False,
        description=(
            "返回行数是否触及 tushare 单次上限 6000。为 true 说明数据可能不完整，"
            "应缩小日期区间后分批取。"
        ),
    )


class DailyPriceResponse(BaseModel):
    code: int = Field(description="业务状态码，0 表示成功。", examples=[0])
    msg: str = Field(description="接口处理结果说明。", examples=["获取历史日线成功"])
    data: DailyPriceData = Field(description="历史日线数据主体。")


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


class IncomeStatementItem(BaseModel):
    """tushare income_vip 单条利润表记录（一行 = 一只股票一个报告期的一种报表类型）。

    说明：
      - `report_type`：1 = 合并报表（累计口径，tushare 默认），2 = 单季合并（单季口径）。
      - `end_date` 是**报告期**（如 20260930），而查询入参里的 `start_date` / `end_date`
        是**公告日**区间，含义不同。
      - tushare 文档标 N（默认不显示）的 10 个字段：本接口没有 fields 入参，
        正常不会被返回，字段定义保留是为了兼容上游返回这些列的场景。
      - 字段名沿用 tushare 原生英文列名，中文含义见各字段 description。
    """

    # 允许 tushare 新增的列透传，避免字段升级后数据被模型过滤掉
    model_config = {"extra": "allow"}

    # —— 表头信息 ——
    ts_code: str | None = Field(default=None, description="TS 代码。", examples=["600519.SH"])
    ann_date: str | None = Field(default=None, description="公告日期，格式 YYYYMMDD。", examples=["20261024"])
    f_ann_date: str | None = Field(default=None, description="实际公告日期，格式 YYYYMMDD。", examples=["20261024"])
    end_date: str | None = Field(default=None, description="报告期，格式 YYYYMMDD。", examples=["20260930"])
    report_type: str | None = Field(
        default=None,
        description="报告类型：1 合并报表（累计）/ 2 单季合并。",
        examples=["1"],
    )
    comp_type: str | None = Field(
        default=None,
        description="公司类型：1 一般工商业 / 2 银行 / 3 保险 / 4 证券 / 7 多元金融。",
        examples=["1"],
    )
    end_type: str | None = Field(default=None, description="报告期类型。")

    # —— 每股收益 ——
    basic_eps: float | None = Field(default=None, description="基本每股收益。")
    diluted_eps: float | None = Field(default=None, description="稀释每股收益。")

    # —— 收入类（一般工商业 / 金融 / 保险各有对应科目） ——
    total_revenue: float | None = Field(default=None, description="营业总收入。")
    revenue: float | None = Field(default=None, description="营业收入。")
    int_income: float | None = Field(default=None, description="利息收入。")
    prem_earned: float | None = Field(default=None, description="已赚保费。")
    comm_income: float | None = Field(default=None, description="手续费及佣金收入。")
    n_commis_income: float | None = Field(default=None, description="手续费及佣金净收入。")
    n_oth_income: float | None = Field(default=None, description="其他经营净收益。")
    n_oth_b_income: float | None = Field(default=None, description="加:其他业务净收益。")
    prem_income: float | None = Field(default=None, description="保险业务收入。")
    out_prem: float | None = Field(default=None, description="减:分出保费。")
    une_prem_reser: float | None = Field(default=None, description="提取未到期责任准备金。")
    reins_income: float | None = Field(default=None, description="其中:分保费收入。")
    n_sec_tb_income: float | None = Field(default=None, description="代理买卖证券业务净收入。")
    n_sec_uw_income: float | None = Field(default=None, description="证券承销业务净收入。")
    n_asset_mg_income: float | None = Field(default=None, description="受托客户资产管理业务净收入。")
    oth_b_income: float | None = Field(default=None, description="其他业务收入。")
    fv_value_chg_gain: float | None = Field(default=None, description="加:公允价值变动净收益。")
    invest_income: float | None = Field(default=None, description="加:投资净收益。")
    ass_invest_income: float | None = Field(default=None, description="其中:对联营企业和合营企业的投资收益。")
    forex_gain: float | None = Field(default=None, description="加:汇兑净收益。")

    # —— 成本与费用 ——
    total_cogs: float | None = Field(default=None, description="营业总成本。")
    oper_cost: float | None = Field(default=None, description="减:营业成本。")
    int_exp: float | None = Field(default=None, description="减:利息支出。")
    comm_exp: float | None = Field(default=None, description="减:手续费及佣金支出。")
    biz_tax_surchg: float | None = Field(default=None, description="减:营业税金及附加。")
    sell_exp: float | None = Field(default=None, description="减:销售费用。")
    admin_exp: float | None = Field(default=None, description="减:管理费用。")
    fin_exp: float | None = Field(default=None, description="减:财务费用。")
    assets_impair_loss: float | None = Field(default=None, description="减:资产减值损失。")
    prem_refund: float | None = Field(default=None, description="退保金。")
    compens_payout: float | None = Field(default=None, description="赔付总支出。")
    reser_insur_liab: float | None = Field(default=None, description="提取保险责任准备金。")
    div_payt: float | None = Field(default=None, description="保户红利支出。")
    reins_exp: float | None = Field(default=None, description="分保费用。")
    oper_exp: float | None = Field(default=None, description="营业支出。")
    compens_payout_refu: float | None = Field(default=None, description="减:摊回赔付支出。")
    insur_reser_refu: float | None = Field(default=None, description="减:摊回保险责任准备金。")
    reins_cost_refund: float | None = Field(default=None, description="减:摊回分保费用。")
    other_bus_cost: float | None = Field(default=None, description="其他业务成本。")

    # —— 利润与收益 ——
    operate_profit: float | None = Field(default=None, description="营业利润。")
    non_oper_income: float | None = Field(default=None, description="加:营业外收入。")
    non_oper_exp: float | None = Field(default=None, description="减:营业外支出。")
    nca_disploss: float | None = Field(default=None, description="其中:减:非流动资产处置净损失。")
    total_profit: float | None = Field(default=None, description="利润总额。")
    income_tax: float | None = Field(default=None, description="所得税费用。")
    n_income: float | None = Field(default=None, description="净利润(含少数股东损益)。")
    n_income_attr_p: float | None = Field(default=None, description="净利润(不含少数股东损益)。")
    minority_gain: float | None = Field(default=None, description="少数股东损益。")
    oth_compr_income: float | None = Field(default=None, description="其他综合收益。")
    t_compr_income: float | None = Field(default=None, description="综合收益总额。")
    compr_inc_attr_p: float | None = Field(default=None, description="归属于母公司(或股东)的综合收益总额。")
    compr_inc_attr_m_s: float | None = Field(default=None, description="归属于少数股东的综合收益总额。")
    ebit: float | None = Field(default=None, description="息税前利润。")
    ebitda: float | None = Field(default=None, description="息税折旧摊销前利润。")
    insurance_exp: float | None = Field(default=None, description="保险业务支出。")
    undist_profit: float | None = Field(default=None, description="年初未分配利润。")
    distable_profit: float | None = Field(default=None, description="可分配利润。")
    rd_exp: float | None = Field(default=None, description="研发费用。")
    fin_exp_int_exp: float | None = Field(default=None, description="财务费用:利息费用。")
    fin_exp_int_inc: float | None = Field(default=None, description="财务费用:利息收入。")

    # —— 利润分配类 ——
    transfer_surplus_rese: float | None = Field(default=None, description="盈余公积转入。")
    transfer_housing_imprest: float | None = Field(default=None, description="住房周转金转入。")
    transfer_oth: float | None = Field(default=None, description="其他转入。")
    adj_lossgain: float | None = Field(default=None, description="调整以前年度损益。")
    withdra_legal_surplus: float | None = Field(default=None, description="提取法定盈余公积。")
    withdra_legal_pubfund: float | None = Field(default=None, description="提取法定公益金。")
    withdra_biz_devfund: float | None = Field(default=None, description="提取企业发展基金。")
    withdra_rese_fund: float | None = Field(default=None, description="提取储备基金。")
    withdra_oth_ersu: float | None = Field(default=None, description="提取任意盈余公积金。")
    workers_welfare: float | None = Field(default=None, description="职工奖金福利。")
    distr_profit_shrhder: float | None = Field(default=None, description="可供股东分配的利润。")
    prfshare_payable_dvd: float | None = Field(default=None, description="应付优先股股利。")
    comshare_payable_dvd: float | None = Field(default=None, description="应付普通股股利。")
    capit_comstock_div: float | None = Field(default=None, description="转作股本的普通股股利。")

    # —— 文档标 N（默认不返回）的字段，保留定义兼容上游返回 ——
    net_after_nr_lp_correct: float | None = Field(default=None, description="扣除非经常性损益后的净利润（更正前）（文档标 N，默认不返回）。")
    credit_impa_loss: float | None = Field(default=None, description="信用减值损失（文档标 N，默认不返回）。")
    net_expo_hedging_benefits: float | None = Field(default=None, description="净敞口套期收益（文档标 N，默认不返回）。")
    oth_impair_loss_assets: float | None = Field(default=None, description="其他资产减值损失（文档标 N，默认不返回）。")
    total_opcost: float | None = Field(
        default=None,
        description="营业总成本（二），口径不含信用减值损失及资产减值损失（文档标 N，默认不返回）。",
    )
    amodcost_fin_assets: float | None = Field(default=None, description="以摊余成本计量的金融资产终止确认收益（文档标 N，默认不返回）。")
    oth_income: float | None = Field(default=None, description="其他收益（文档标 N，默认不返回）。")
    asset_disp_income: float | None = Field(default=None, description="资产处置收益（文档标 N，默认不返回）。")
    continued_net_profit: float | None = Field(default=None, description="持续经营净利润（文档标 N，默认不返回）。")
    end_net_profit: float | None = Field(default=None, description="终止经营净利润（文档标 N，默认不返回）。")

    update_flag: str | None = Field(
        default=None,
        description="更新标识：1 最新，0 修正前。",
        examples=["1"],
    )


class IncomeStatementData(BaseModel):
    items: list[IncomeStatementItem] = Field(
        description="利润表记录列表：一行 = 一只股票一个报告期的一种报表类型。"
    )
    total: int = Field(description="记录数。", examples=[86])
    truncated: bool = Field(
        default=False,
        description=(
            "返回行数是否触及 tushare 单次上限 10000。为 true 说明数据可能不完整，"
            "应缩小公告日区间后分批取。"
        ),
    )


class IncomeStatementResponse(BaseModel):
    code: int = Field(description="业务状态码，0 表示成功。", examples=[0])
    msg: str = Field(description="接口处理结果说明。", examples=["获取利润表成功"])
    data: IncomeStatementData = Field(description="利润表数据主体。")


class BalanceSheetItem(BaseModel):
    """tushare balancesheet_vip 单条资产负债表记录（一行 = 一只股票一个报告期的一种报表类型）。

    字段名沿用 tushare 原生英文名，按「资产 → 负债 → 权益」顺序排列。
    report_type：1 = 合并报表，2 = 单季合并。
    """

    ts_code: str | None = Field(default=None, description="TS股票代码。", examples=["600519.SH"])
    ann_date: str | None = Field(default=None, description="公告日期。", examples=["20261024"])
    f_ann_date: str | None = Field(default=None, description="实际公告日期。", examples=["20261024"])
    end_date: str | None = Field(default=None, description="报告期。", examples=["20260930"])
    report_type: str | None = Field(default=None, description="报表类型：1 合并报表 / 2 单季合并。", examples=["1"])
    comp_type: str | None = Field(default=None, description="公司类型（1一般工商业2银行3保险4证券7多元金融）。", examples=["1"])
    end_type: str | None = Field(default=None, description="报告期类型。", examples=["3"])
    total_share: float | None = Field(default=None, description="期末总股本（股）。")
    cap_rese: float | None = Field(default=None, description="资本公积金。")
    undistr_porfit: float | None = Field(default=None, description="未分配利润。")
    surplus_rese: float | None = Field(default=None, description="盈余公积金。")
    special_rese: float | None = Field(default=None, description="专项储备。")
    money_cap: float | None = Field(default=None, description="货币资金。")
    trad_asset: float | None = Field(default=None, description="交易性金融资产。")
    notes_receiv: float | None = Field(default=None, description="应收票据。")
    accounts_receiv: float | None = Field(default=None, description="应收账款。")
    oth_receiv: float | None = Field(default=None, description="其他应收款。")
    prepayment: float | None = Field(default=None, description="预付款项。")
    div_receiv: float | None = Field(default=None, description="应收股利。")
    int_receiv: float | None = Field(default=None, description="应收利息。")
    inventories: float | None = Field(default=None, description="存货。")
    amor_exp: float | None = Field(default=None, description="待摊费用。")
    nca_within_1y: float | None = Field(default=None, description="一年内到期的非流动资产。")
    sett_rsrv: float | None = Field(default=None, description="结算备付金。")
    loanto_oth_bank_fi: float | None = Field(default=None, description="拆出资金。")
    premium_receiv: float | None = Field(default=None, description="应收保费。")
    reinsur_receiv: float | None = Field(default=None, description="应收分保账款。")
    reinsur_res_receiv: float | None = Field(default=None, description="应收分保合同准备金。")
    pur_resale_fa: float | None = Field(default=None, description="买入返售金融资产。")
    oth_cur_assets: float | None = Field(default=None, description="其他流动资产。")
    total_cur_assets: float | None = Field(default=None, description="流动资产合计。")
    fa_avail_for_sale: float | None = Field(default=None, description="可供出售金融资产。")
    htm_invest: float | None = Field(default=None, description="持有至到期投资。")
    lt_eqt_invest: float | None = Field(default=None, description="长期股权投资。")
    invest_real_estate: float | None = Field(default=None, description="投资性房地产。")
    time_deposits: float | None = Field(default=None, description="定期存款。")
    oth_assets: float | None = Field(default=None, description="其他资产。")
    lt_rec: float | None = Field(default=None, description="长期应收款。")
    fix_assets: float | None = Field(default=None, description="固定资产。")
    cip: float | None = Field(default=None, description="在建工程。")
    const_materials: float | None = Field(default=None, description="工程物资。")
    fixed_assets_disp: float | None = Field(default=None, description="固定资产清理。")
    produc_bio_assets: float | None = Field(default=None, description="生产性生物资产。")
    oil_and_gas_assets: float | None = Field(default=None, description="油气资产。")
    intan_assets: float | None = Field(default=None, description="无形资产。")
    r_and_d: float | None = Field(default=None, description="研发支出。")
    goodwill: float | None = Field(default=None, description="商誉。")
    lt_amor_exp: float | None = Field(default=None, description="长期待摊费用。")
    defer_tax_assets: float | None = Field(default=None, description="递延所得税资产。")
    decr_in_disbur: float | None = Field(default=None, description="发放贷款及垫款。")
    oth_nca: float | None = Field(default=None, description="其他非流动资产。")
    total_nca: float | None = Field(default=None, description="非流动资产合计。")
    cash_reser_cb: float | None = Field(default=None, description="现金及存放中央银行款项。")
    depos_in_oth_bfi: float | None = Field(default=None, description="存放同业和其它金融机构款项。")
    prec_metals: float | None = Field(default=None, description="贵金属。")
    deriv_assets: float | None = Field(default=None, description="衍生金融资产。")
    rr_reins_une_prem: float | None = Field(default=None, description="应收分保未到期责任准备金。")
    rr_reins_outstd_cla: float | None = Field(default=None, description="应收分保未决赔款准备金。")
    rr_reins_lins_liab: float | None = Field(default=None, description="应收分保寿险责任准备金。")
    rr_reins_lthins_liab: float | None = Field(default=None, description="应收分保长期健康险责任准备金。")
    refund_depos: float | None = Field(default=None, description="存出保证金。")
    ph_pledge_loans: float | None = Field(default=None, description="保户质押贷款。")
    refund_cap_depos: float | None = Field(default=None, description="存出资本保证金。")
    indep_acct_assets: float | None = Field(default=None, description="独立账户资产。")
    client_depos: float | None = Field(default=None, description="其中：客户资金存款。")
    client_prov: float | None = Field(default=None, description="其中：客户备付金。")
    transac_seat_fee: float | None = Field(default=None, description="其中:交易席位费。")
    invest_as_receiv: float | None = Field(default=None, description="应收款项类投资。")
    total_assets: float | None = Field(default=None, description="资产总计。")
    lt_borr: float | None = Field(default=None, description="长期借款。")
    st_borr: float | None = Field(default=None, description="短期借款。")
    cb_borr: float | None = Field(default=None, description="向中央银行借款。")
    depos_ib_deposits: float | None = Field(default=None, description="吸收存款及同业存放。")
    loan_oth_bank: float | None = Field(default=None, description="拆入资金。")
    trading_fl: float | None = Field(default=None, description="交易性金融负债。")
    notes_payable: float | None = Field(default=None, description="应付票据。")
    acct_payable: float | None = Field(default=None, description="应付账款。")
    adv_receipts: float | None = Field(default=None, description="预收款项。")
    sold_for_repur_fa: float | None = Field(default=None, description="卖出回购金融资产款。")
    comm_payable: float | None = Field(default=None, description="应付手续费及佣金。")
    payroll_payable: float | None = Field(default=None, description="应付职工薪酬。")
    taxes_payable: float | None = Field(default=None, description="应交税费。")
    int_payable: float | None = Field(default=None, description="应付利息。")
    div_payable: float | None = Field(default=None, description="应付股利。")
    oth_payable: float | None = Field(default=None, description="其他应付款。")
    acc_exp: float | None = Field(default=None, description="预提费用。")
    deferred_inc: float | None = Field(default=None, description="递延收益。")
    st_bonds_payable: float | None = Field(default=None, description="应付短期债券。")
    payable_to_reinsurer: float | None = Field(default=None, description="应付分保账款。")
    rsrv_insur_cont: float | None = Field(default=None, description="保险合同准备金。")
    acting_trading_sec: float | None = Field(default=None, description="代理买卖证券款。")
    acting_uw_sec: float | None = Field(default=None, description="代理承销证券款。")
    non_cur_liab_due_1y: float | None = Field(default=None, description="一年内到期的非流动负债。")
    oth_cur_liab: float | None = Field(default=None, description="其他流动负债。")
    total_cur_liab: float | None = Field(default=None, description="流动负债合计。")
    bond_payable: float | None = Field(default=None, description="应付债券。")
    lt_payable: float | None = Field(default=None, description="长期应付款。")
    specific_payables: float | None = Field(default=None, description="专项应付款。")
    estimated_liab: float | None = Field(default=None, description="预计负债。")
    defer_tax_liab: float | None = Field(default=None, description="递延所得税负债。")
    defer_inc_non_cur_liab: float | None = Field(default=None, description="递延收益-非流动负债。")
    oth_ncl: float | None = Field(default=None, description="其他非流动负债。")
    total_ncl: float | None = Field(default=None, description="非流动负债合计。")
    depos_oth_bfi: float | None = Field(default=None, description="同业和其它金融机构存放款项。")
    deriv_liab: float | None = Field(default=None, description="衍生金融负债。")
    depos: float | None = Field(default=None, description="吸收存款。")
    agency_bus_liab: float | None = Field(default=None, description="代理业务负债。")
    oth_liab: float | None = Field(default=None, description="其他负债。")
    prem_receiv_adva: float | None = Field(default=None, description="预收保费。")
    depos_received: float | None = Field(default=None, description="存入保证金。")
    ph_invest: float | None = Field(default=None, description="保户储金及投资款。")
    reser_une_prem: float | None = Field(default=None, description="未到期责任准备金。")
    reser_outstd_claims: float | None = Field(default=None, description="未决赔款准备金。")
    reser_lins_liab: float | None = Field(default=None, description="寿险责任准备金。")
    reser_lthins_liab: float | None = Field(default=None, description="长期健康险责任准备金。")
    indept_acc_liab: float | None = Field(default=None, description="独立账户负债。")
    pledge_borr: float | None = Field(default=None, description="其中:质押借款。")
    indem_payable: float | None = Field(default=None, description="应付赔付款。")
    policy_div_payable: float | None = Field(default=None, description="应付保单红利。")
    total_liab: float | None = Field(default=None, description="负债合计。")
    treasury_share: float | None = Field(default=None, description="减:库存股。")
    ordin_risk_reser: float | None = Field(default=None, description="一般风险准备。")
    forex_differ: float | None = Field(default=None, description="外币报表折算差额。")
    invest_loss_unconf: float | None = Field(default=None, description="未确认的投资损失。")
    minority_int: float | None = Field(default=None, description="少数股东权益。")
    total_hldr_eqy_exc_min_int: float | None = Field(default=None, description="股东权益合计(不含少数股东权益)。")
    total_hldr_eqy_inc_min_int: float | None = Field(default=None, description="股东权益合计(含少数股东权益)。")
    total_liab_hldr_eqy: float | None = Field(default=None, description="负债及股东权益总计。")
    lt_payroll_payable: float | None = Field(default=None, description="长期应付职工薪酬。")
    oth_comp_income: float | None = Field(default=None, description="其他综合收益。")
    oth_eqt_tools: float | None = Field(default=None, description="其他权益工具。")
    oth_eqt_tools_p_shr: float | None = Field(default=None, description="其他权益工具(优先股)。")
    lending_funds: float | None = Field(default=None, description="融出资金。")
    acc_receivable: float | None = Field(default=None, description="应收款项。")
    st_fin_payable: float | None = Field(default=None, description="应付短期融资款。")
    payables: float | None = Field(default=None, description="应付款项。")
    hfs_assets: float | None = Field(default=None, description="持有待售的资产。")
    hfs_sales: float | None = Field(default=None, description="持有待售的负债。")
    cost_fin_assets: float | None = Field(default=None, description="以摊余成本计量的金融资产。")
    fair_value_fin_assets: float | None = Field(default=None, description="以公允价值计量且其变动计入其他综合收益的金融资产。")
    cip_total: float | None = Field(default=None, description="在建工程(合计)(元)。")
    oth_pay_total: float | None = Field(default=None, description="其他应付款(合计)(元)。")
    long_pay_total: float | None = Field(default=None, description="长期应付款(合计)(元)。")
    debt_invest: float | None = Field(default=None, description="债权投资(元)。")
    oth_debt_invest: float | None = Field(default=None, description="其他债权投资(元)。")
    oth_eq_invest: float | None = Field(default=None, description="其他权益工具投资(元)（文档标 N，默认不返回）。")
    oth_illiq_fin_assets: float | None = Field(default=None, description="其他非流动金融资产(元)（文档标 N，默认不返回）。")
    oth_eq_ppbond: float | None = Field(default=None, description="其他权益工具:永续债(元)（文档标 N，默认不返回）。")
    receiv_financing: float | None = Field(default=None, description="应收款项融资（文档标 N，默认不返回）。")
    use_right_assets: float | None = Field(default=None, description="使用权资产（文档标 N，默认不返回）。")
    lease_liab: float | None = Field(default=None, description="租赁负债（文档标 N，默认不返回）。")
    contract_assets: float | None = Field(default=None, description="合同资产。")
    contract_liab: float | None = Field(default=None, description="合同负债。")
    accounts_receiv_bill: float | None = Field(default=None, description="应收票据及应收账款。")
    accounts_pay: float | None = Field(default=None, description="应付票据及应付账款。")
    oth_rcv_total: float | None = Field(default=None, description="其他应收款(合计)（元）。")
    fix_assets_total: float | None = Field(default=None, description="固定资产(合计)(元)。")

    update_flag: str | None = Field(
        default=None,
        description="更新标识：1 最新，0 修正前。",
        examples=["1"],
    )


class BalanceSheetData(BaseModel):
    items: list[BalanceSheetItem] = Field(
        description="资产负债表记录列表：一行 = 一只股票一个报告期的一种报表类型。"
    )
    total: int = Field(description="记录数。", examples=[86])
    truncated: bool = Field(
        default=False,
        description=(
            "返回行数是否触及 tushare 单次上限 10000。为 true 说明数据可能不完整，"
            "应改用 period 按单期分批取。"
        ),
    )


class BalanceSheetResponse(BaseModel):
    code: int = Field(description="业务状态码，0 表示成功。", examples=[0])
    msg: str = Field(description="接口处理结果说明。", examples=["获取资产负债表成功"])
    data: BalanceSheetData = Field(description="资产负债表数据主体。")


class CashflowItem(BaseModel):
    """tushare cashflow_vip 单条现金流量表记录（一行 = 一只股票一个报告期的一种报表类型）。

    字段名沿用 tushare 原生英文名，按「经营活动 → 投资活动 → 筹资活动 → 补充资料」顺序排列。
    report_type：1 = 合并报表，2 = 单季合并。
    """

    ts_code: str | None = Field(default=None, description="TS股票代码。", examples=["600519.SH"])
    ann_date: str | None = Field(default=None, description="公告日期。", examples=["20261024"])
    f_ann_date: str | None = Field(default=None, description="实际公告日期。", examples=["20261024"])
    end_date: str | None = Field(default=None, description="报告期。", examples=["20260930"])
    comp_type: str | None = Field(default=None, description="公司类型(1一般工商业2银行3保险4证券7多元金融)。", examples=["1"])
    report_type: str | None = Field(default=None, description="报表类型：1 合并报表 / 2 单季合并。", examples=["1"])
    end_type: str | None = Field(default=None, description="报告期类型。", examples=["3"])
    net_profit: float | None = Field(default=None, description="净利润。")
    finan_exp: float | None = Field(default=None, description="财务费用。")
    c_fr_sale_sg: float | None = Field(default=None, description="销售商品、提供劳务收到的现金。")
    recp_tax_rends: float | None = Field(default=None, description="收到的税费返还。")
    n_depos_incr_fi: float | None = Field(default=None, description="客户存款和同业存放款项净增加额。")
    n_incr_loans_cb: float | None = Field(default=None, description="向中央银行借款净增加额。")
    n_inc_borr_oth_fi: float | None = Field(default=None, description="向其他金融机构拆入资金净增加额。")
    prem_fr_orig_contr: float | None = Field(default=None, description="收到原保险合同保费取得的现金。")
    n_incr_insured_dep: float | None = Field(default=None, description="保户储金净增加额。")
    n_reinsur_prem: float | None = Field(default=None, description="收到再保业务现金净额。")
    n_incr_disp_tfa: float | None = Field(default=None, description="处置交易性金融资产净增加额。")
    ifc_cash_incr: float | None = Field(default=None, description="收取利息和手续费净增加额。")
    n_incr_disp_faas: float | None = Field(default=None, description="处置可供出售金融资产净增加额。")
    n_incr_loans_oth_bank: float | None = Field(default=None, description="拆入资金净增加额。")
    n_cap_incr_repur: float | None = Field(default=None, description="回购业务资金净增加额。")
    c_fr_oth_operate_a: float | None = Field(default=None, description="收到其他与经营活动有关的现金。")
    c_inf_fr_operate_a: float | None = Field(default=None, description="经营活动现金流入小计。")
    c_paid_goods_s: float | None = Field(default=None, description="购买商品、接受劳务支付的现金。")
    c_paid_to_for_empl: float | None = Field(default=None, description="支付给职工以及为职工支付的现金。")
    c_paid_for_taxes: float | None = Field(default=None, description="支付的各项税费。")
    n_incr_clt_loan_adv: float | None = Field(default=None, description="客户贷款及垫款净增加额。")
    n_incr_dep_cbob: float | None = Field(default=None, description="存放央行和同业款项净增加额。")
    c_pay_claims_orig_inco: float | None = Field(default=None, description="支付原保险合同赔付款项的现金。")
    pay_handling_chrg: float | None = Field(default=None, description="支付手续费的现金。")
    pay_comm_insur_plcy: float | None = Field(default=None, description="支付保单红利的现金。")
    oth_cash_pay_oper_act: float | None = Field(default=None, description="支付其他与经营活动有关的现金。")
    st_cash_out_act: float | None = Field(default=None, description="经营活动现金流出小计。")
    n_cashflow_act: float | None = Field(default=None, description="经营活动产生的现金流量净额。")
    oth_recp_ral_inv_act: float | None = Field(default=None, description="收到其他与投资活动有关的现金。")
    c_disp_withdrwl_invest: float | None = Field(default=None, description="收回投资收到的现金。")
    c_recp_return_invest: float | None = Field(default=None, description="取得投资收益收到的现金。")
    n_recp_disp_fiolta: float | None = Field(default=None, description="处置固定资产、无形资产和其他长期资产收回的现金净额。")
    n_recp_disp_sobu: float | None = Field(default=None, description="处置子公司及其他营业单位收到的现金净额。")
    stot_inflows_inv_act: float | None = Field(default=None, description="投资活动现金流入小计。")
    c_pay_acq_const_fiolta: float | None = Field(default=None, description="购建固定资产、无形资产和其他长期资产支付的现金。")
    c_paid_invest: float | None = Field(default=None, description="投资支付的现金。")
    n_disp_subs_oth_biz: float | None = Field(default=None, description="取得子公司及其他营业单位支付的现金净额。")
    oth_pay_ral_inv_act: float | None = Field(default=None, description="支付其他与投资活动有关的现金。")
    n_incr_pledge_loan: float | None = Field(default=None, description="质押贷款净增加额。")
    stot_out_inv_act: float | None = Field(default=None, description="投资活动现金流出小计。")
    n_cashflow_inv_act: float | None = Field(default=None, description="投资活动产生的现金流量净额。")
    c_recp_borrow: float | None = Field(default=None, description="取得借款收到的现金。")
    proc_issue_bonds: float | None = Field(default=None, description="发行债券收到的现金。")
    oth_cash_recp_ral_fnc_act: float | None = Field(default=None, description="收到其他与筹资活动有关的现金。")
    stot_cash_in_fnc_act: float | None = Field(default=None, description="筹资活动现金流入小计。")
    free_cashflow: float | None = Field(default=None, description="企业自由现金流量。")
    c_prepay_amt_borr: float | None = Field(default=None, description="偿还债务支付的现金。")
    c_pay_dist_dpcp_int_exp: float | None = Field(default=None, description="分配股利、利润或偿付利息支付的现金。")
    incl_dvd_profit_paid_sc_ms: float | None = Field(default=None, description="其中:子公司支付给少数股东的股利、利润。")
    oth_cashpay_ral_fnc_act: float | None = Field(default=None, description="支付其他与筹资活动有关的现金。")
    stot_cashout_fnc_act: float | None = Field(default=None, description="筹资活动现金流出小计。")
    n_cash_flows_fnc_act: float | None = Field(default=None, description="筹资活动产生的现金流量净额。")
    eff_fx_flu_cash: float | None = Field(default=None, description="汇率变动对现金的影响。")
    n_incr_cash_cash_equ: float | None = Field(default=None, description="现金及现金等价物净增加额。")
    c_cash_equ_beg_period: float | None = Field(default=None, description="期初现金及现金等价物余额。")
    c_cash_equ_end_period: float | None = Field(default=None, description="期末现金及现金等价物余额。")
    c_recp_cap_contrib: float | None = Field(default=None, description="吸收投资收到的现金。")
    incl_cash_rec_saims: float | None = Field(default=None, description="其中:子公司吸收少数股东投资收到的现金。")
    uncon_invest_loss: float | None = Field(default=None, description="未确认投资损失。")
    prov_depr_assets: float | None = Field(default=None, description="加:资产减值准备。")
    depr_fa_coga_dpba: float | None = Field(default=None, description="固定资产折旧、油气资产折耗、生产性生物资产折旧。")
    amort_intang_assets: float | None = Field(default=None, description="无形资产摊销。")
    lt_amort_deferred_exp: float | None = Field(default=None, description="长期待摊费用摊销。")
    decr_deferred_exp: float | None = Field(default=None, description="待摊费用减少。")
    incr_acc_exp: float | None = Field(default=None, description="预提费用增加。")
    loss_disp_fiolta: float | None = Field(default=None, description="处置固定、无形资产和其他长期资产的损失。")
    loss_scr_fa: float | None = Field(default=None, description="固定资产报废损失。")
    loss_fv_chg: float | None = Field(default=None, description="公允价值变动损失。")
    invest_loss: float | None = Field(default=None, description="投资损失。")
    decr_def_inc_tax_assets: float | None = Field(default=None, description="递延所得税资产减少。")
    incr_def_inc_tax_liab: float | None = Field(default=None, description="递延所得税负债增加。")
    decr_inventories: float | None = Field(default=None, description="存货的减少。")
    decr_oper_payable: float | None = Field(default=None, description="经营性应收项目的减少。")
    incr_oper_payable: float | None = Field(default=None, description="经营性应付项目的增加。")
    others: float | None = Field(default=None, description="其他。")
    im_net_cashflow_oper_act: float | None = Field(default=None, description="经营活动产生的现金流量净额(间接法)。")
    conv_debt_into_cap: float | None = Field(default=None, description="债务转为资本。")
    conv_copbonds_due_within_1y: float | None = Field(default=None, description="一年内到期的可转换公司债券。")
    fa_fnc_leases: float | None = Field(default=None, description="融资租入固定资产。")
    im_n_incr_cash_equ: float | None = Field(default=None, description="现金及现金等价物净增加额(间接法)。")
    net_dism_capital_add: float | None = Field(default=None, description="拆出资金净增加额。")
    net_cash_rece_sec: float | None = Field(default=None, description="代理买卖证券收到的现金净额(元)。")
    credit_impa_loss: float | None = Field(default=None, description="信用减值损失。")
    use_right_asset_dep: float | None = Field(default=None, description="使用权资产折旧。")
    oth_loss_asset: float | None = Field(default=None, description="其他资产减值损失。")
    end_bal_cash: float | None = Field(default=None, description="现金的期末余额。")
    beg_bal_cash: float | None = Field(default=None, description="减:现金的期初余额。")
    end_bal_cash_equ: float | None = Field(default=None, description="加:现金等价物的期末余额。")
    beg_bal_cash_equ: float | None = Field(default=None, description="减:现金等价物的期初余额。")

    update_flag: str | None = Field(
        default=None,
        description="更新标志(1最新）。",
        examples=["1"],
    )


class CashflowData(BaseModel):
    items: list[CashflowItem] = Field(
        description="现金流量表记录列表：一行 = 一只股票一个报告期的一种报表类型。"
    )
    total: int = Field(description="记录数。", examples=[86])
    truncated: bool = Field(
        default=False,
        description=(
            "返回行数是否触及 tushare 单次上限 10000。为 true 说明数据可能不完整，"
            "应改用 period 按单期分批取。"
        ),
    )


class CashflowResponse(BaseModel):
    code: int = Field(description="业务状态码，0 表示成功。", examples=[0])
    msg: str = Field(description="接口处理结果说明。", examples=["获取现金流量表成功"])
    data: CashflowData = Field(description="现金流量表数据主体。")


class IndustryClassifyItem(BaseModel):
    """tushare index_classify 单条申万行业分类（一行 = 一个行业节点）。"""

    # 允许 tushare 新增的列透传，避免字段升级后数据被模型过滤掉
    model_config = {"extra": "allow"}

    index_code: str | None = Field(default=None, description="指数代码。", examples=["801010.SI"])
    industry_name: str | None = Field(default=None, description="行业名称。", examples=["农林牧渔"])
    level: str | None = Field(default=None, description="行业分级：L1 一级 / L2 二级 / L3 三级。", examples=["L1"])
    industry_code: str | None = Field(default=None, description="行业代码。", examples=["110000"])
    is_pub: str | None = Field(default=None, description="是否发布：Y 是 / N 否。", examples=["Y"])
    parent_code: str | None = Field(default=None, description="父级行业代码。")


class IndustryClassifyData(BaseModel):
    items: list[IndustryClassifyItem] = Field(
        description="申万行业分类列表：一行 = 一个行业节点（L1/L2/L3）。"
    )
    total: int = Field(description="记录数。", examples=[35])
    truncated: bool = Field(
        default=False,
        description="返回行数是否触及单次上限 6000。为 true 说明数据可能不完整。",
    )


class IndustryClassifyResponse(BaseModel):
    code: int = Field(description="业务状态码，0 表示成功。", examples=[0])
    msg: str = Field(description="接口处理结果说明。", examples=["获取申万行业分类成功"])
    data: IndustryClassifyData = Field(description="申万行业分类数据主体。")


class IndustryMemberItem(BaseModel):
    """tushare index_member_all 单条申万行业成分（一行 = 一只股票在一个行业中的归属记录）。"""

    # 允许 tushare 新增的列透传，避免字段升级后数据被模型过滤掉
    model_config = {"extra": "allow"}

    l1_code: str | None = Field(default=None, description="申万一级行业代码。", examples=["801010.SI"])
    l1_name: str | None = Field(default=None, description="申万一级行业名称。", examples=["农林牧渔"])
    l2_code: str | None = Field(default=None, description="申万二级行业代码。")
    l2_name: str | None = Field(default=None, description="申万二级行业名称。")
    l3_code: str | None = Field(default=None, description="申万三级行业代码。")
    l3_name: str | None = Field(default=None, description="申万三级行业名称。")
    ts_code: str | None = Field(default=None, description="TS 股票代码。", examples=["600519.SH"])
    name: str | None = Field(default=None, description="股票名称。")
    in_date: str | None = Field(default=None, description="纳入日期，YYYYMMDD。")
    out_date: str | None = Field(default=None, description="剔除日期，YYYYMMDD。")
    is_new: str | None = Field(
        default=None, description="是否最新：Y 是 / N 否。", examples=["Y"]
    )


class IndustryMemberData(BaseModel):
    items: list[IndustryMemberItem] = Field(
        description="申万行业成分列表：一行 = 一只股票在一个行业中的归属记录。"
    )
    total: int = Field(description="记录数。", examples=[5400])
    truncated: bool = Field(
        default=False,
        description=(
            "返回行数是否触及单次上限 10000。为 true 说明数据可能不完整，"
            "应缩小行业范围或加 is_new 后分批取。"
        ),
    )


class IndustryMemberResponse(BaseModel):
    code: int = Field(description="业务状态码，0 表示成功。", examples=[0])
    msg: str = Field(description="接口处理结果说明。", examples=["获取申万行业成分成功"])
    data: IndustryMemberData = Field(description="申万行业成分数据主体。")

