/** 图表分组：日线组 / 季度指标组 / 分红送股组，各自渲染为一张图 */
export type StockChartGroupKey = 'daily' | 'quarterly' | 'dividend'

/** 图表 Y 轴分组：单位一致的指标共用一条轴（同一张图内） */
export type StockChartAxisKey =
  | 'price'
  | 'ratio'
  | 'multiple'
  | 'share'
  | 'marketCap'
  | 'perShare'
  | 'profit'

/** 指标数据来源：每日指标 / 分红送股 / 股东户数 / 财务指标 / 三大报表 */
export type StockChartSource =
  | 'price'
  | 'dividend'
  | 'shareholder'
  | 'indicator'
  | 'income'
  | 'balance'
  | 'cashflow'

export interface StockChartGroupConfig {
  key: StockChartGroupKey
  /** 分组标题（指标选择区） */
  label: string
  /** 分组说明 */
  description: string
  /** 所属图表序号：日线在上（0）、季度指标居中（1）、分红送股在下（2） */
  index: number
}

/** 分组顺序即上下图表顺序 */
export const STOCK_CHART_GROUPS: StockChartGroupConfig[] = [
  { key: 'daily', label: '日线指标', description: '每日行情与估值', index: 0 },
  { key: 'quarterly', label: '季度指标', description: '财务指标 / 三大报表（按报告期）', index: 1 },
  { key: 'dividend', label: '分红送股', description: '事件级，按除权除息日落位', index: 2 },
]

export interface StockChartAxisConfig {
  key: StockChartAxisKey
  /** 轴单位（展示在 Y 轴顶部） */
  unit: string
  /** 刻度是否按万 / 亿缩写（大数轴） */
  compact?: boolean
  /** 是否强制从 0 开始（柱状 / 每股指标更直观） */
  zeroBase?: boolean
}

export interface StockChartMetricConfig {
  key: string
  label: string
  /** 所属分组：日线 / 季度指标 / 分红送股 */
  group: StockChartGroupKey
  /** 数据来源（对应接口返回的数据段） */
  source: StockChartSource
  /** 取值字段：price / dividend / shareholder 为点上的字段名，indicator 为 values 的 key，三大报表为列名 */
  field: string
  /** tag 前缀：指标来自哪张表 */
  tableLabel: string
  /** 所属 Y 轴分组 */
  axis: StockChartAxisKey
  /** 图表类型：line 折线 / bar 柱状 */
  chartType: 'line' | 'bar'
  /** 单位（tooltip 展示） */
  unit: string
  /** 数值换算倍率（如金额 元 → 亿元） */
  scale?: number
  /** 图表颜色 */
  color: string
  /** 稀疏点（非每日数据，展示数据点标记） */
  sparse?: boolean
  /** 指标口径说明 */
  description?: string
}

/** Y 轴分组配置 */
export const STOCK_CHART_AXES: Record<StockChartAxisKey, StockChartAxisConfig> = {
  price: { key: 'price', unit: '元' },
  ratio: { key: 'ratio', unit: '%' },
  multiple: { key: 'multiple', unit: '倍' },
  share: { key: 'share', unit: '万股', compact: true },
  marketCap: { key: 'marketCap', unit: '万元', compact: true },
  perShare: { key: 'perShare', unit: '每股', zeroBase: true },
  // 金额类指标（净利润 / 三大报表）统一换算成亿元展示，共用一条轴
  profit: { key: 'profit', unit: '亿元', compact: true, zeroBase: true },
}

/** 三大报表指标单位换算：元 → 亿元 */
const YUAN_TO_YI = 1e-8

/**
 * 股票详情图表可选的指标
 * 顺序即指标选择区的展示顺序，也是同一张图内多 Y 轴分组的先后顺序
 */
export const STOCK_CHART_METRICS: StockChartMetricConfig[] = [
  // ===== 日线级别（每日指标 stock_price_daily_v2）=====
  {
    key: 'close',
    label: '收盘价',
    group: 'daily',
    source: 'price',
    field: 'close',
    tableLabel: '每日指标',
    axis: 'price',
    chartType: 'line',
    unit: '元',
    color: '#7C3AED',
    description: '每日指标：不复权收盘价',
  },
  {
    key: 'turnoverRateF',
    label: '换手率(自由流通)',
    group: 'daily',
    source: 'price',
    field: 'turnoverRateF',
    tableLabel: '每日指标',
    axis: 'ratio',
    chartType: 'line',
    unit: '%',
    color: '#14B8A6',
    description: '每日指标：换手率（成交量 / 自由流通股数）',
  },
  {
    key: 'volumeRatio',
    label: '量比',
    group: 'daily',
    source: 'price',
    field: 'volumeRatio',
    tableLabel: '每日指标',
    axis: 'multiple',
    chartType: 'line',
    unit: '倍',
    color: '#F59E0B',
    description: '每日指标：量比（VOL / MA）',
  },
  {
    key: 'peTtm',
    label: '市盈率TTM',
    group: 'daily',
    source: 'price',
    field: 'peTtm',
    tableLabel: '每日指标',
    axis: 'multiple',
    chartType: 'line',
    unit: '倍',
    color: '#EC4899',
    description: '每日指标：市盈率 TTM（总市值 / 净利润 TTM），亏损时为空',
  },
  {
    key: 'pb',
    label: '市净率',
    group: 'daily',
    source: 'price',
    field: 'pb',
    tableLabel: '每日指标',
    axis: 'multiple',
    chartType: 'line',
    unit: '倍',
    color: '#8B5CF6',
    description: '每日指标：市净率',
  },
  {
    key: 'ps',
    label: '市销率',
    group: 'daily',
    source: 'price',
    field: 'ps',
    tableLabel: '每日指标',
    axis: 'multiple',
    chartType: 'line',
    unit: '倍',
    color: '#A855F7',
    description: '每日指标：市销率（总市值 / 营业收入，最新年报）',
  },
  {
    key: 'dvTtm',
    label: '股息率TTM',
    group: 'daily',
    source: 'price',
    field: 'dvTtm',
    tableLabel: '每日指标',
    axis: 'ratio',
    chartType: 'line',
    unit: '%',
    color: '#10B981',
    description: '每日指标：股息率 TTM',
  },
  {
    key: 'dvRatio',
    label: '股息率',
    group: 'daily',
    source: 'price',
    field: 'dvRatio',
    tableLabel: '每日指标',
    axis: 'ratio',
    chartType: 'line',
    unit: '%',
    color: '#22C55E',
    description: '每日指标：股息率',
  },
  {
    key: 'totalShare',
    label: '总股本',
    group: 'daily',
    source: 'price',
    field: 'totalShare',
    tableLabel: '每日指标',
    axis: 'share',
    chartType: 'line',
    unit: '万股',
    color: '#6366F1',
    description: '每日指标：总股本（万股）',
  },
  {
    key: 'floatShare',
    label: '流通股本',
    group: 'daily',
    source: 'price',
    field: 'floatShare',
    tableLabel: '每日指标',
    axis: 'share',
    chartType: 'line',
    unit: '万股',
    color: '#0EA5E9',
    description: '每日指标：流通股本（万股）',
  },
  {
    key: 'freeShare',
    label: '自由流通股本',
    group: 'daily',
    source: 'price',
    field: 'freeShare',
    tableLabel: '每日指标',
    axis: 'share',
    chartType: 'line',
    unit: '万股',
    color: '#38BDF8',
    description: '每日指标：自由流通股本（万股）',
  },
  {
    key: 'totalMv',
    label: '总市值',
    group: 'daily',
    source: 'price',
    field: 'totalMv',
    tableLabel: '每日指标',
    axis: 'marketCap',
    chartType: 'line',
    unit: '万元',
    color: '#F97316',
    description: '每日指标：总市值（万元）',
  },
  {
    key: 'circMv',
    label: '流通市值',
    group: 'daily',
    source: 'price',
    field: 'circMv',
    tableLabel: '每日指标',
    axis: 'marketCap',
    chartType: 'line',
    unit: '万元',
    color: '#F43F5E',
    description: '每日指标：流通市值（万元）',
  },

  // ===== 分红送股：事件级（stock_dividend），独立图表按事件日展示 =====
  {
    key: 'stkDiv',
    label: '每股送转',
    group: 'dividend',
    source: 'dividend',
    field: 'stkDiv',
    tableLabel: '分红送股',
    // 与每股分红同属「每股」量级，共用一条轴，避免网格轴过多
    axis: 'perShare',
    chartType: 'bar',
    unit: '股',
    color: '#FB7185',
    sparse: true,
    description: '分红送股表：每股送转合计（股），按除权除息日落位',
  },
  {
    key: 'cashDivTax',
    label: '每股分红(税前)',
    group: 'dividend',
    source: 'dividend',
    field: 'cashDivTax',
    tableLabel: '分红送股',
    axis: 'perShare',
    chartType: 'bar',
    unit: '元/股',
    color: '#F43F5E',
    sparse: true,
    description: '分红送股表：每股分红（税前，元），按除权除息日落位',
  },

  // ===== 季度级别：财务指标（stock_financial_indicator_v2）=====
  {
    key: 'profit_dedt',
    label: '扣非净利润',
    group: 'quarterly',
    source: 'indicator',
    field: 'profit_dedt',
    tableLabel: '财务指标',
    axis: 'profit',
    chartType: 'line',
    unit: '亿元',
    scale: YUAN_TO_YI,
    color: '#0EA5E9',
    sparse: true,
    description: '财务指标表：归母扣非净利润（元，展示换算为亿元），按报告期末落位',
  },

  // ===== 季度级别：利润表（stock_income_statement_v2，口径由详情页开关切换 1 合并 / 2 单季合并）=====
  {
    key: 'income_revenue',
    label: '营业收入',
    group: 'quarterly',
    source: 'income',
    field: 'revenue',
    tableLabel: '利润表',
    axis: 'profit',
    chartType: 'line',
    unit: '亿元',
    scale: YUAN_TO_YI,
    color: '#7C3AED',
    sparse: true,
    description: '利润表：营业收入（元，展示换算为亿元）',
  },
  {
    key: 'income_operCost',
    label: '营业成本',
    group: 'quarterly',
    source: 'income',
    field: 'oper_cost',
    tableLabel: '利润表',
    axis: 'profit',
    chartType: 'line',
    unit: '亿元',
    scale: YUAN_TO_YI,
    color: '#EC4899',
    sparse: true,
    description: '利润表：营业成本（元，展示换算为亿元）',
  },
  {
    key: 'income_nIncomeAttrP',
    label: '归母净利润',
    group: 'quarterly',
    source: 'income',
    field: 'n_income_attr_p',
    tableLabel: '利润表',
    axis: 'profit',
    chartType: 'line',
    unit: '亿元',
    scale: YUAN_TO_YI,
    color: '#F59E0B',
    sparse: true,
    description: '利润表：归属于母公司股东的净利润（元，展示换算为亿元）',
  },
  {
    key: 'income_investIncome',
    label: '投资收益',
    group: 'quarterly',
    source: 'income',
    field: 'invest_income',
    tableLabel: '利润表',
    axis: 'profit',
    chartType: 'line',
    unit: '亿元',
    scale: YUAN_TO_YI,
    color: '#10B981',
    sparse: true,
    description: '利润表：投资收益（元，展示换算为亿元）',
  },
  {
    key: 'income_finExp',
    label: '财务费用',
    group: 'quarterly',
    source: 'income',
    field: 'fin_exp',
    tableLabel: '利润表',
    axis: 'profit',
    chartType: 'line',
    unit: '亿元',
    scale: YUAN_TO_YI,
    color: '#14B8A6',
    sparse: true,
    description: '利润表：财务费用（元，展示换算为亿元）',
  },

  // ===== 季度级别：资产负债表（stock_balance_sheet_v2，时点余额，不区分累计/单季口径）=====
  {
    key: 'balance_moneyCap',
    label: '货币资金',
    group: 'quarterly',
    source: 'balance',
    field: 'money_cap',
    tableLabel: '资产负债表',
    axis: 'profit',
    chartType: 'line',
    unit: '亿元',
    scale: YUAN_TO_YI,
    color: '#6366F1',
    sparse: true,
    description: '资产负债表：货币资金（元，展示换算为亿元）',
  },
  {
    key: 'balance_accountsReceiv',
    label: '应收账款',
    group: 'quarterly',
    source: 'balance',
    field: 'accounts_receiv',
    tableLabel: '资产负债表',
    axis: 'profit',
    chartType: 'line',
    unit: '亿元',
    scale: YUAN_TO_YI,
    color: '#8B5CF6',
    sparse: true,
    description: '资产负债表：应收账款（元，展示换算为亿元）',
  },
  {
    key: 'balance_inventories',
    label: '存货',
    group: 'quarterly',
    source: 'balance',
    field: 'inventories',
    tableLabel: '资产负债表',
    axis: 'profit',
    chartType: 'line',
    unit: '亿元',
    scale: YUAN_TO_YI,
    color: '#A855F7',
    sparse: true,
    description: '资产负债表：存货（元，展示换算为亿元）',
  },
  {
    key: 'balance_totalAssets',
    label: '资产总计',
    group: 'quarterly',
    source: 'balance',
    field: 'total_assets',
    tableLabel: '资产负债表',
    axis: 'profit',
    chartType: 'line',
    unit: '亿元',
    scale: YUAN_TO_YI,
    color: '#F97316',
    sparse: true,
    description: '资产负债表：资产总计（元，展示换算为亿元）',
  },
  {
    key: 'balance_totalLiab',
    label: '负债合计',
    group: 'quarterly',
    source: 'balance',
    field: 'total_liab',
    tableLabel: '资产负债表',
    axis: 'profit',
    chartType: 'line',
    unit: '亿元',
    scale: YUAN_TO_YI,
    color: '#F43F5E',
    sparse: true,
    description: '资产负债表：负债合计（元，展示换算为亿元）',
  },
  {
    key: 'balance_contractLiab',
    label: '合同负债',
    group: 'quarterly',
    source: 'balance',
    field: 'contract_liab',
    tableLabel: '资产负债表',
    axis: 'profit',
    chartType: 'line',
    unit: '亿元',
    scale: YUAN_TO_YI,
    color: '#D946EF',
    sparse: true,
    description: '资产负债表：合同负债（元，展示换算为亿元）',
  },

  // ===== 季度级别：现金流量表（stock_cashflow_statement_v2，口径由详情页开关切换 1 合并 / 2 单季合并）=====
  {
    key: 'cashflow_saleSg',
    label: '销售商品、提供劳务收到的现金',
    group: 'quarterly',
    source: 'cashflow',
    field: 'c_fr_sale_sg',
    tableLabel: '现金流量表',
    axis: 'profit',
    chartType: 'line',
    unit: '亿元',
    scale: YUAN_TO_YI,
    color: '#22C55E',
    sparse: true,
    description: '现金流量表：销售商品、提供劳务收到的现金（元，展示换算为亿元）',
  },
  {
    key: 'cashflow_nCashflowAct',
    label: '经营活动产生的现金流量净额',
    group: 'quarterly',
    source: 'cashflow',
    field: 'n_cashflow_act',
    tableLabel: '现金流量表',
    axis: 'profit',
    chartType: 'line',
    unit: '亿元',
    scale: YUAN_TO_YI,
    color: '#0EA5E9',
    sparse: true,
    description: '现金流量表：经营活动产生的现金流量净额（元，展示换算为亿元）',
  },
  {
    key: 'cashflow_capEx',
    label: '购建固定资产、无形资产和其他长期资产支付的现金（资本开支）',
    group: 'quarterly',
    source: 'cashflow',
    field: 'c_pay_acq_const_fiolta',
    tableLabel: '现金流量表',
    axis: 'profit',
    chartType: 'line',
    unit: '亿元',
    scale: YUAN_TO_YI,
    color: '#F59E0B',
    sparse: true,
    description: '现金流量表：购建固定资产、无形资产和其他长期资产支付的现金（资本开支，元，展示换算为亿元）',
  },
  {
    key: 'cashflow_nCashflowInvAct',
    label: '投资活动产生的现金流量净额',
    group: 'quarterly',
    source: 'cashflow',
    field: 'n_cashflow_inv_act',
    tableLabel: '现金流量表',
    axis: 'profit',
    chartType: 'line',
    unit: '亿元',
    scale: YUAN_TO_YI,
    color: '#8B5CF6',
    sparse: true,
    description: '现金流量表：投资活动产生的现金流量净额（元，展示换算为亿元）',
  },
  {
    key: 'cashflow_nCashflowFncAct',
    label: '筹资活动产生的现金流量净额',
    group: 'quarterly',
    source: 'cashflow',
    field: 'n_cash_flows_fnc_act',
    tableLabel: '现金流量表',
    axis: 'profit',
    chartType: 'line',
    unit: '亿元',
    scale: YUAN_TO_YI,
    color: '#EC4899',
    sparse: true,
    description: '现金流量表：筹资活动产生的现金流量净额（元，展示换算为亿元）',
  },
  {
    key: 'cashflow_cashEquEnd',
    label: '现金等价物的期末余额',
    group: 'quarterly',
    source: 'cashflow',
    field: 'c_cash_equ_end_period',
    tableLabel: '现金流量表',
    axis: 'profit',
    chartType: 'line',
    unit: '亿元',
    scale: YUAN_TO_YI,
    color: '#06B6D4',
    sparse: true,
    description: '现金流量表：现金及现金等价物期末余额（c_cash_equ_end_period，元，展示换算为亿元）',
  },
]

/** 默认展示的指标：日线（收盘价、股息率）+ 季度（扣非净利润）+ 分红送股（每股分红） */
export const DEFAULT_STOCK_CHART_METRICS: Record<StockChartGroupKey, string[]> = {
  daily: ['close', 'dvRatio'],
  quarterly: ['profit_dedt'],
  dividend: ['cashDivTax'],
}

/** 按分组取可选的指标列表 */
export function getGroupMetrics(group: StockChartGroupKey): StockChartMetricConfig[] {
  return STOCK_CHART_METRICS.filter((metric) => metric.group === group)
}

/** 需要向图表接口请求的财务指标字段（财务指标类指标字段并集） */
export const STOCK_CHART_INDICATOR_FIELDS: string = STOCK_CHART_METRICS.filter(
  (metric) => metric.source === 'indicator',
)
  .map((metric) => metric.field)
  .join(',')

/** 利润表 / 现金流量表的报告类型：1 合并报表（累计）/ 2 单季合并；资产负债表为时点余额，不区分口径 */
export type StockReportType = '1' | '2'
