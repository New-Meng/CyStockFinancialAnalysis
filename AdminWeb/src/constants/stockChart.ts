/** 图表 Y 轴分组：单位一致的指标共用一条轴 */
export type StockChartAxisKey = 'price' | 'perShare' | 'ratio' | 'multiple' | 'marketCap' | 'holder'

/** 指标数据来源：每日指标 / 分红送股 / 股东户数 / 财务指标 */
export type StockChartSource = 'price' | 'dividend' | 'shareholder' | 'indicator'

export interface StockChartAxisConfig {
  key: StockChartAxisKey
  /** 轴单位（展示在 Y 轴顶部） */
  unit: string
  /** 刻度是否按万 / 亿缩写（股东户数等大数） */
  compact?: boolean
  /** 是否强制从 0 开始（分红柱状图所在轴开启后柱子从 0 起，更直观） */
  zeroBase?: boolean
}

export interface StockChartMetricConfig {
  key: string
  label: string
  /** 数据来源 */
  source: StockChartSource
  /** 取值字段：price / dividend / shareholder 为点上的字段名，indicator 为 values 的 key */
  field: string
  /** 所属 Y 轴分组 */
  axis: StockChartAxisKey
  /** 图表类型：line 折线 / bar 柱状 */
  chartType: 'line' | 'bar'
  /** 单位（tooltip 展示） */
  unit: string
  /** 数值换算倍率（如总市值 万元 → 亿元） */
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
  perShare: { key: 'perShare', unit: '元/股', zeroBase: true },
  ratio: { key: 'ratio', unit: '%' },
  multiple: { key: 'multiple', unit: '倍' },
  marketCap: { key: 'marketCap', unit: '亿元' },
  holder: { key: 'holder', unit: '户', compact: true },
}

/**
 * 股票详情图表可选的 12 个指标
 * 顺序即右上角选择区的展示顺序，也是多 Y 轴分组的先后顺序
 */
export const STOCK_CHART_METRICS: StockChartMetricConfig[] = [
  {
    key: 'close',
    label: '收盘价',
    source: 'price',
    field: 'close',
    axis: 'price',
    chartType: 'line',
    unit: '元',
    color: '#7C3AED',
    description: '每日指标：不复权收盘价',
  },
  {
    key: 'peTtm',
    label: '市盈率TTM',
    source: 'price',
    field: 'peTtm',
    axis: 'multiple',
    chartType: 'line',
    unit: '倍',
    color: '#EC4899',
    description: '每日指标：市盈率（TTM），亏损时为空',
  },
  {
    key: 'pb',
    label: '市净率',
    source: 'price',
    field: 'pb',
    axis: 'multiple',
    chartType: 'line',
    unit: '倍',
    color: '#F59E0B',
    description: '每日指标：市净率',
  },
  {
    key: 'dvRatio',
    label: '股息率',
    source: 'price',
    field: 'dvRatio',
    axis: 'ratio',
    chartType: 'line',
    unit: '%',
    color: '#10B981',
    description: '每日指标：股息率',
  },
  {
    key: 'dvTtm',
    label: '股息率TTM',
    source: 'price',
    field: 'dvTtm',
    axis: 'ratio',
    chartType: 'line',
    unit: '%',
    color: '#14B8A6',
    description: '每日指标：股息率（TTM）',
  },
  {
    key: 'turnoverRate',
    label: '换手率',
    source: 'price',
    field: 'turnoverRate',
    axis: 'ratio',
    chartType: 'line',
    unit: '%',
    color: '#6366F1',
    description: '每日指标：换手率',
  },
  {
    key: 'totalMv',
    label: '总市值',
    source: 'price',
    field: 'totalMv',
    axis: 'marketCap',
    chartType: 'line',
    unit: '亿元',
    scale: 0.0001,
    color: '#8B5CF6',
    description: '每日指标：总市值（原始单位万元，展示换算为亿元）',
  },
  {
    key: 'circMv',
    label: '流通市值',
    source: 'price',
    field: 'circMv',
    axis: 'marketCap',
    chartType: 'line',
    unit: '亿元',
    scale: 0.0001,
    color: '#A855F7',
    description: '每日指标：流通市值（原始单位万元，展示换算为亿元）',
  },
  {
    key: 'holderNum',
    label: '股东人数',
    source: 'shareholder',
    field: 'holderNum',
    axis: 'holder',
    chartType: 'line',
    unit: '户',
    color: '#3B82F6',
    sparse: true,
    description: '股东户数：按报告期末落位到最近交易日',
  },
  {
    key: 'cashDivTax',
    label: '分红',
    source: 'dividend',
    field: 'cashDivTax',
    axis: 'perShare',
    chartType: 'bar',
    unit: '元/股',
    color: '#F43F5E',
    sparse: true,
    description: '分红实施：每股分红（税前），按除权除息日落位',
  },
  {
    key: 'eps',
    label: '每股收益',
    source: 'indicator',
    field: 'eps',
    axis: 'perShare',
    chartType: 'line',
    unit: '元',
    color: '#0EA5E9',
    sparse: true,
    description: '财务指标：基本每股收益（EPS）',
  },
  {
    key: 'roe',
    label: '净资产收益率',
    source: 'indicator',
    field: 'roe',
    axis: 'ratio',
    chartType: 'line',
    unit: '%',
    color: '#84CC16',
    sparse: true,
    description: '财务指标：净资产收益率（ROE）',
  },
]

/** 默认展示的指标：收盘价 + 股息率 + 股东人数 + 分红 */
export const DEFAULT_STOCK_CHART_METRICS: string[] = [
  'close',
  'dvRatio',
  'holderNum',
  'cashDivTax',
]

/** 需要向图表接口请求的财务指标字段（指标类指标字段并集） */
export const STOCK_CHART_INDICATOR_FIELDS: string = STOCK_CHART_METRICS.filter(
  (metric) => metric.source === 'indicator',
)
  .map((metric) => metric.field)
  .join(',')
