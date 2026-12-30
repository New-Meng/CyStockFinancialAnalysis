/** 季度指标报告期筛选：全部 / 一季报 / 中报 / 三季报 / 年报 */
export type QuarterlyReportPeriod = 'all' | 'q1' | 'h1' | 'q3' | 'annual'

export interface QuarterlyReportPeriodOption {
  value: QuarterlyReportPeriod
  label: string
}

/** 报告期筛选项（季度图右上角下拉） */
export const QUARTERLY_REPORT_PERIOD_OPTIONS: QuarterlyReportPeriodOption[] = [
  { value: 'all', label: '全部' },
  { value: 'q1', label: '一季报' },
  { value: 'h1', label: '中报' },
  { value: 'q3', label: '三季报' },
  { value: 'annual', label: '年报' },
]

/** 各报告期对应报告期末月份 */
const QUARTERLY_PERIOD_MONTH: Record<Exclude<QuarterlyReportPeriod, 'all'>, number> = {
  q1: 3,
  h1: 6,
  q3: 9,
  annual: 12,
}

/** 按当前日期推算所在季度的报告期：Q1→一季报、Q2→中报、Q3→三季报、Q4→年报 */
export function getCurrentQuarterlyReportPeriod(
  now: Date = new Date(),
): Exclude<QuarterlyReportPeriod, 'all'> {
  const month = now.getMonth() + 1
  if (month <= 3) return 'q1'
  if (month <= 6) return 'h1'
  if (month <= 9) return 'q3'
  return 'annual'
}

/** 判断报告期末日期（YYYY-MM-DD / YYYYMMDD）是否属于指定报告期 */
export function matchesQuarterlyReportPeriod(
  endDate: string,
  period: QuarterlyReportPeriod,
): boolean {
  if (period === 'all') return true
  const match = /^(\d{4})-?(\d{2})/.exec(endDate.trim())
  if (!match) return false
  return Number(match[2]) === QUARTERLY_PERIOD_MONTH[period]
}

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
  | 'turnover'
  | 'days'
  | 'holders'

/** 指标数据来源：每日指标 / 分红送股 / 股东户数 / 财务指标（stock_financial_indicator_v2） */
export type StockChartSource = 'price' | 'dividend' | 'shareholder' | 'indicator'

/**
 * 指标适用行业口径：
 * - general：普通行业
 * - financial：银行 / 金融 / 保险（券商、保险、多元金融等非银金融）
 * 未标注 scope 的指标为两类共用。
 */
export type StockMetricScope = 'general' | 'financial'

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
  { key: 'quarterly', label: '季度指标', description: '基本面财务指标（按报告期）', index: 1 },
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
  /** 指标展示名（简短常用名，用于指标芯片、图例与 tooltip） */
  label: string
  /** 指标全称 / 计算口径：鼠标悬浮时展示为「label（fullName）」，如「销售净利率（净利润/营业总收入）」 */
  fullName?: string
  /** 所属分组：日线 / 季度指标 / 分红送股 */
  group: StockChartGroupKey
  /** 数据来源（对应接口返回的数据段） */
  source: StockChartSource
  /** 取值字段：price / dividend / shareholder 为点上的字段名，indicator 为财务指标 values 的 key */
  field: string
  /** tag 前缀：指标分类 / 来源表 */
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
  /** 适用行业口径：不填表示普通行业与银行金融保险共用 */
  scope?: StockMetricScope
}

/** Y 轴分组配置 */
export const STOCK_CHART_AXES: Record<StockChartAxisKey, StockChartAxisConfig> = {
  price: { key: 'price', unit: '元' },
  ratio: { key: 'ratio', unit: '%' },
  multiple: { key: 'multiple', unit: '倍' },
  share: { key: 'share', unit: '万股', compact: true },
  marketCap: { key: 'marketCap', unit: '万元', compact: true },
  perShare: { key: 'perShare', unit: '每股', zeroBase: true },
  // 金额类指标（扣非净利润 / 息税前利润）统一换算成亿元展示，共用一条轴
  profit: { key: 'profit', unit: '亿元', compact: true, zeroBase: true },
  // 周转率类指标（次）
  turnover: { key: 'turnover', unit: '次' },
  // 营业周期等天数类指标
  days: { key: 'days', unit: '天' },
  // 股东人数（户，大数轴按万缩写）
  holders: { key: 'holders', unit: '户', compact: true },
}

/** 金额类财务指标单位换算：元 → 亿元 */
const YUAN_TO_YI = 1e-8

interface QuarterlyIndicatorSeed {
  /** 字段名（stock_financial_indicator_v2 列名，或后端支持的报表关联/衍生字段名） */
  field: string
  /** 指标展示名（简短常用名） */
  label: string
  /** 指标全称 / 计算口径：悬浮提示展示为「label（fullName）」；不填表示 label 已足够完整 */
  fullName?: string
  /** 子分类标签（同时用于指标选择区小标题与 tooltip 前缀） */
  tableLabel: string
  axis: StockChartAxisKey
  unit: string
  /** 数值换算倍率（元 → 亿元） */
  scale?: number
  /** 仅某类行业展示；不填为两类共用 */
  scope?: StockMetricScope
  /** 自定义说明：不填时按「财务指标表：label」生成 */
  description?: string
}

/**
 * 季度指标定义（按业务分组）：
 *  - 成长指标：归母净利润、归母净利润同比增长率、扣非净利润、扣非净利润同比增长率、营业总收入、营业总收入同比增长率、股东人数
 *  - 每股指标：每股收益、每股净资产、每股资本公积金、每股未分配利润、每股经营现金流
 *  - 盈利能力指标：销售净利率、销售毛利率、净资产收益率、ROA、净现比、收现比、经营活动现金流净额、自由现金流(fcff)
 *  - 营运能力：营业周期、存货周转率、存货周转天数、应收账款周转天数、总资产周转率
 *  - 偿债能力指标：流动比率、速动比率、产权比率、资产负债率、现金比率、权益乘数
 *
 * 数据来源：
 *  - 指标类字段取自 stock_financial_indicator_v2（tushare fina_indicator_vip）；
 *  - 归母净利润（n_income_attr_p）、营业总收入（total_revenue）由后端按报告期关联利润表 stock_income_statement_v2，
 *    经营活动现金流净额（n_cashflow_act）关联现金流量表 stock_cashflow_statement_v2（均取 report_type=1 合并报表口径）；
 *  - 净现比（ocf_to_n_income）由后端按「经营活动现金流净额 / 净利润（n_income）」实时计算；
 *  - 股东人数（holder_num）指标表没有该字段，由后端按报告期关联股东人数表 stock_shareholder_total_v2 取 holder_num。
 *  - 收现比（salescash_to_or）、存货周转率（inv_turn）、存货周转天数（invturn_days）、应收账款周转天数（arturn_days）
 *    直接取指标表字段（表结构已有，数据待同步侧补齐）。
 *
 * 行业口径差异：
 *  - 普通行业：ROA 取 `roa`（总资产净利率）；
 *  - 银行 / 金融 / 保险：ROA 改取 `roa_dp`（总资产净利率·杜邦分析），并隐藏不适用于金融行业的通用指标
 *    （销售毛利率、存货/应收周转、流动比率/速动比率/现金比率、营业周期、自由现金流等）。
 */
const QUARTERLY_INDICATOR_SEEDS: QuarterlyIndicatorSeed[] = [
  // ---- 成长指标 ----
  {
    field: 'n_income_attr_p',
    label: '归母净利润',
    tableLabel: '成长指标',
    axis: 'profit',
    unit: '亿元',
    scale: YUAN_TO_YI,
    description: '关联利润表 stock_income_statement_v2：归属于母公司所有者的净利润 n_income_attr_p（report_type=1 合并报表口径，亿元）',
  },
  { field: 'netprofit_yoy', label: '归母净利润同比增长率', tableLabel: '成长指标', axis: 'ratio', unit: '%' },
  { field: 'profit_dedt', label: '扣非净利润', tableLabel: '成长指标', axis: 'profit', unit: '亿元', scale: YUAN_TO_YI },
  { field: 'dt_netprofit_yoy', label: '扣非净利润同比增长率', tableLabel: '成长指标', axis: 'ratio', unit: '%' },
  {
    field: 'total_revenue',
    label: '营业总收入',
    tableLabel: '成长指标',
    axis: 'profit',
    unit: '亿元',
    scale: YUAN_TO_YI,
    description: '关联利润表 stock_income_statement_v2：营业总收入 total_revenue（report_type=1 合并报表口径，亿元）',
  },
  { field: 'tr_yoy', label: '营业总收入同比增长率', tableLabel: '成长指标', axis: 'ratio', unit: '%' },
  {
    field: 'holder_num',
    label: '股东人数',
    tableLabel: '成长指标',
    axis: 'holders',
    unit: '户',
    description: '关联股东人数表 stock_shareholder_total_v2：股东户数 holder_num（按报告期末对齐，户）',
  },

  // ---- 每股指标 ----
  { field: 'eps', label: '每股收益', tableLabel: '每股指标', axis: 'perShare', unit: '元' },
  { field: 'bps', label: '每股净资产', tableLabel: '每股指标', axis: 'perShare', unit: '元' },
  { field: 'capital_rese_ps', label: '每股资本公积金', tableLabel: '每股指标', axis: 'perShare', unit: '元' },
  { field: 'undist_profit_ps', label: '每股未分配利润', tableLabel: '每股指标', axis: 'perShare', unit: '元' },
  { field: 'ocfps', label: '每股经营现金流', tableLabel: '每股指标', axis: 'perShare', unit: '元' },

  // ---- 盈利能力指标 ----
  { field: 'netprofit_margin', label: '销售净利率', fullName: '净利润/营业收入', tableLabel: '盈利能力指标', axis: 'ratio', unit: '%' },
  { field: 'grossprofit_margin', label: '销售毛利率', tableLabel: '盈利能力指标', axis: 'ratio', unit: '%', scope: 'general' },
  { field: 'roe_dt', label: 'ROE', fullName: '净资产收益率，扣非口径 roe_dt', tableLabel: '盈利能力指标', axis: 'ratio', unit: '%' },
  { field: 'roa', label: 'ROA', fullName: '总资产净利率', tableLabel: '盈利能力指标', axis: 'ratio', unit: '%', scope: 'general' },
  { field: 'roa_dp', label: 'ROA', fullName: '总资产净利率·杜邦分析', tableLabel: '盈利能力指标', axis: 'ratio', unit: '%', scope: 'financial' },
  {
    field: 'ocf_to_n_income',
    label: '净现比',
    fullName: '经营活动现金流净额/净利润',
    tableLabel: '盈利能力指标',
    axis: 'multiple',
    unit: '倍',
    description: '经营活动现金流净额 n_cashflow_act / 净利润 n_income（关联利润表与现金流量表 report_type=1 实时计算，倍）',
  },
  {
    field: 'salescash_to_or',
    label: '收现比',
    fullName: '销售商品、提供劳务收到的现金/营业收入',
    tableLabel: '盈利能力指标',
    axis: 'ratio',
    unit: '%',
  },
  {
    field: 'n_cashflow_act',
    label: '经营活动现金流净额',
    tableLabel: '盈利能力指标',
    axis: 'profit',
    unit: '亿元',
    scale: YUAN_TO_YI,
    description: '关联现金流量表 stock_cashflow_statement_v2：经营活动产生的现金流量净额 n_cashflow_act（report_type=1 合并报表口径，亿元）',
  },
  {
    field: 'fcff',
    label: '自由现金流',
    fullName: '企业自由现金流量(fcff)',
    tableLabel: '盈利能力指标',
    axis: 'profit',
    unit: '亿元',
    scale: YUAN_TO_YI,
    scope: 'general',
  },

  // ---- 营运能力 ----
  { field: 'turn_days', label: '营业周期', tableLabel: '营运能力', axis: 'days', unit: '天', scope: 'general' },
  { field: 'inv_turn', label: '存货周转率', tableLabel: '营运能力', axis: 'turnover', unit: '次', scope: 'general' },
  { field: 'invturn_days', label: '存货周转天数', tableLabel: '营运能力', axis: 'days', unit: '天', scope: 'general' },
  { field: 'arturn_days', label: '应收账款周转天数', tableLabel: '营运能力', axis: 'days', unit: '天', scope: 'general' },
  { field: 'assets_turn', label: '总资产周转率', tableLabel: '营运能力', axis: 'turnover', unit: '次' },

  // ---- 偿债能力指标 ----
  { field: 'current_ratio', label: '流动比率', tableLabel: '偿债能力指标', axis: 'multiple', unit: '倍', scope: 'general' },
  { field: 'quick_ratio', label: '速动比率', tableLabel: '偿债能力指标', axis: 'multiple', unit: '倍', scope: 'general' },
  { field: 'debt_to_eqt', label: '产权比率', tableLabel: '偿债能力指标', axis: 'multiple', unit: '倍' },
  { field: 'debt_to_assets', label: '资产负债率', tableLabel: '偿债能力指标', axis: 'ratio', unit: '%' },
  { field: 'cash_ratio', label: '现金比率', tableLabel: '偿债能力指标', axis: 'multiple', unit: '倍', scope: 'general' },
  { field: 'assets_to_eqt', label: '权益乘数', tableLabel: '偿债能力指标', axis: 'multiple', unit: '倍' },
]

/** 季度指标配色（循环使用） */
const QUARTERLY_PALETTE = [
  '#7C3AED', '#EC4899', '#0EA5E9', '#10B981', '#F59E0B', '#EF4444',
  '#6366F1', '#14B8A6', '#F97316', '#8B5CF6', '#22C55E', '#DB2777',
  '#06B6D4', '#CA8A04', '#A855F7', '#0D9488',
]

/** 由 seed 生成季度指标配置 */
function buildQuarterlyMetrics(): StockChartMetricConfig[] {
  return QUARTERLY_INDICATOR_SEEDS.map((seed, index) => ({
    key: seed.field,
    label: seed.label,
    fullName: seed.fullName,
    group: 'quarterly',
    source: 'indicator',
    field: seed.field,
    tableLabel: seed.tableLabel,
    axis: seed.axis,
    chartType: 'line',
    unit: seed.unit,
    scale: seed.scale,
    color: QUARTERLY_PALETTE[index % QUARTERLY_PALETTE.length],
    sparse: true,
    scope: seed.scope,
    description:
      seed.description ??
      `财务指标表：${seed.label}${seed.fullName ? `（${seed.fullName}）` : ''}（${seed.unit}）`,
  }))
}

/** 指标悬浮提示文案：有 fullName 时展示「简称（全称 / 计算口径）」，否则退回描述 */
export function getMetricHoverText(metric: StockChartMetricConfig): string {
  return metric.fullName ? `${metric.label}（${metric.fullName}）` : (metric.description ?? metric.label)
}

/** 银行 / 金融 / 保险行业关键词（stock_basic.industry） */
const FINANCIAL_INDUSTRIES = ['银行', '保险', '证券', '多元金融', '信托', '期货', '金融']

/** 根据所属行业判定指标口径：银行金融保险 / 普通行业 */
export function resolveStockMetricScope(industry?: string | null): StockMetricScope {
  const name = (industry ?? '').trim()
  return FINANCIAL_INDUSTRIES.some((keyword) => name.includes(keyword)) ? 'financial' : 'general'
}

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
    // 蓝色与「每股分红(税前)」的玫红区分度更大
    color: '#3B82F6',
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
  {
    key: 'fenhonglv',
    label: '分红率',
    fullName: '现金分红总额/归母净利润',
    group: 'dividend',
    source: 'dividend',
    field: 'fenhonglv',
    tableLabel: '分红送股',
    // 百分比量级，单独用比例轴，避免与每股指标混轴
    axis: 'ratio',
    chartType: 'line',
    unit: '%',
    color: '#10B981',
    sparse: true,
    description: '分红送股表：分红率（%）= 现金分红总额 / 同期归母净利润 × 100，按除权除息日落位；需先跑衍生指标任务回填',
  },
  {
    key: 'fenhongtotal',
    label: '分红金额',
    fullName: '现金分红总额（税前）',
    group: 'dividend',
    source: 'dividend',
    field: 'fenhongtotal',
    tableLabel: '分红送股',
    // 金额量级换算成亿元，与季度指标金额共用「亿元」轴口径
    axis: 'profit',
    chartType: 'bar',
    unit: '亿元',
    scale: YUAN_TO_YI,
    color: '#F59E0B',
    sparse: true,
    description: '分红送股表：现金分红总额（元转亿元，税前：每股派现 × 股权登记日前最近交易日总股本），按除权除息日落位；需先跑衍生指标任务回填',
  },

  // ===== 季度级别：财务指标（stock_financial_indicator_v2 + 报表关联字段）=====
  // 具体指标由本文件 QUARTERLY_INDICATOR_SEEDS 生成（成长 / 每股 / 盈利能力 / 营运能力 / 偿债能力 五组）
  ...buildQuarterlyMetrics(),
]

/**
 * 默认展示的指标：
 * - 日线：收盘价 + 换手率（自由流通）+ 量比
 * - 季度：ROE（roe_dt）+ 销售毛利率 + 扣非净利润 + 归母净利润
 * - 分红送股：每股送转 + 每股分红(税前) + 分红率（分红金额默认不勾选，需要时手动点选）
 */
export const DEFAULT_STOCK_CHART_METRICS: Record<StockChartGroupKey, string[]> = {
  daily: ['close', 'turnoverRateF', 'volumeRatio'],
  quarterly: ['roe_dt', 'grossprofit_margin', 'profit_dedt', 'n_income_attr_p'],
  dividend: ['stkDiv', 'cashDivTax', 'fenhonglv'],
}

/** 按分组取可选的指标列表；传入 scope 时过滤掉不适用于该行业口径的指标 */
export function getGroupMetrics(
  group: StockChartGroupKey,
  scope?: StockMetricScope,
): StockChartMetricConfig[] {
  return STOCK_CHART_METRICS.filter((metric) => {
    if (metric.group !== group) return false
    if (!scope || !metric.scope) return true
    return metric.scope === scope
  })
}

/** 分组内的指标子分类（按指标出现顺序聚合，如每股 / 盈利 / 成长…） */
export function getGroupMetricSections(
  group: StockChartGroupKey,
  scope?: StockMetricScope,
): Array<{ label: string; metrics: StockChartMetricConfig[] }> {
  const sections: Array<{ label: string; metrics: StockChartMetricConfig[] }> = []
  getGroupMetrics(group, scope).forEach((metric) => {
    const last = sections[sections.length - 1]
    if (last && last.label === metric.tableLabel) {
      last.metrics.push(metric)
      return
    }
    sections.push({ label: metric.tableLabel, metrics: [metric] })
  })
  return sections
}

/** 需要向图表接口请求的财务指标字段（季度指标组全部字段并集，覆盖普通行业与金融口径） */
export const STOCK_CHART_INDICATOR_FIELDS: string = STOCK_CHART_METRICS.filter(
  (metric) => metric.source === 'indicator',
)
  .map((metric) => metric.field)
  .join(',')

/** 图表接口单次最多接受 20 个指标字段，前端按此批量分批请求后合并 indicators */
export const STOCK_CHART_INDICATOR_BATCH_SIZE = 20
