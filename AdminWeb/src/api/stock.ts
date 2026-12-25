import { httpGet } from './http'

/** 股票基础信息条目（对应 stock_code_name_v2，与后端 StockBasicItem 一致） */
export interface StockBasicItem {
  /** TS 代码（带交易所后缀），如 600519.SH */
  tsCode: string
  /** 股票代码（不带后缀），如 600519 */
  symbol: string
  /** 股票名称 */
  name: string
  /** 地域 */
  area?: string | null
  /** 所属行业 */
  industry?: string | null
  /** 股票全称 */
  fullname?: string | null
  /** 英文全称 */
  enname?: string | null
  /** 拼音缩写 */
  cnspell?: string | null
  /** 市场类型：主板 / 创业板 / 科创板 / CDR / 北交所 */
  market?: string | null
  /** 交易所：SSE / SZSE / BSE */
  exchange?: string | null
  /** 交易货币 */
  currType?: string | null
  /** 上市状态：L 上市 / D 退市 / G 过会未交易 / P 暂停上市 / UN 未上市 */
  listStatus?: string | null
  /** 上市日期，原始格式 YYYYMMDD */
  listDate?: string | null
  /** 退市日期，原始格式 YYYYMMDD */
  delistDate?: string | null
  /** 是否沪深港通标的：N 否 / H 沪股通 / S 深股通 */
  isHs?: string | null
  /** 实控人名称 */
  actName?: string | null
  /** 实控人企业性质 */
  actEntType?: string | null
}

/** 股票列表查询参数 */
export interface StockListParams {
  /** 股票代码，精确匹配（不带后缀）；带 '.' 时按 tsCode 精确匹配 */
  symbol?: string
  /** 股票名称，包含匹配 */
  name?: string
  /** 地区，包含匹配 */
  area?: string
  /** 所属行业，包含匹配 */
  industry?: string
  /** 实控人企业性质，包含匹配 */
  actEntType?: string
  /** 页码，从 1 开始，默认 1 */
  page?: number
  /** 每页条数，默认 20，范围 1~100 */
  size?: number
}

/** 股票列表分页结果（复用后端公共 PageResult） */
export interface StockPage {
  total: number
  page: number
  size: number
  pages: number
  items: StockBasicItem[]
}

/**
 * 分页查询股票基础信息列表（按 ts_code 升序）
 * GET /api/v2/reptile/stock/list
 */
export function fetchStockList(params: StockListParams = {}): Promise<StockPage> {
  return httpGet<StockPage>('/v2/reptile/stock/list', params)
}

/** 股价基准点（stock_price_daily_v2 每日指标，不复权收盘价） */
export interface StockPricePoint {
  /** 交易日 yyyy-MM-dd */
  tradeDate: string
  /** 当日收盘价（元，不复权） */
  close?: number | null
  /** 换手率（%） */
  turnoverRate?: number | null
  /** 量比 */
  volumeRatio?: number | null
  /** 市盈率 TTM（亏损为 null） */
  peTtm?: number | null
  /** 市净率 */
  pb?: number | null
  /** 股息率（%） */
  dvRatio?: number | null
  /** 股息率 TTM（%） */
  dvTtm?: number | null
  /** 总市值（万元） */
  totalMv?: number | null
  /** 流通市值（万元） */
  circMv?: number | null
}

/** 分红送股事件点（仅 div_proc = '实施'） */
export interface StockDividendPoint {
  /** 分红年度（报告期末） */
  endDate: string
  /** 实施进度，固定为「实施」 */
  divProc: string
  /** 除权除息日 */
  exDate?: string | null
  /** 股权登记日 */
  recordDate?: string | null
  /** 事件原始日期（exDate，缺失时为 recordDate） */
  rawDate: string
  /** 对齐后的交易日（不晚于 rawDate 的最近交易日），基准区间内无交易日时为 null */
  alignDate?: string | null
  /** 每股送转合计（股） */
  stkDiv?: number | null
  /** 每股送股比例（股） */
  stkBoRate?: number | null
  /** 每股转增比例（股） */
  stkCoRate?: number | null
  /** 每股分红（税后，元） */
  cashDiv?: number | null
  /** 每股分红（税前，元） */
  cashDivTax?: number | null
}

/** 历史股东户数点（stock_shareholder_total_v2） */
export interface StockShareholderPoint {
  /** 截止日期（报告期末） */
  endDate: string
  /** 公告日期，可能为空 */
  annDate?: string | null
  /** 对齐后的交易日 */
  alignDate?: string | null
  /** 股东户数 */
  holderNum?: number | null
}

/** 财务关键指标点（stock_financial_indicator_v2） */
export interface StockIndicatorPoint {
  /** 报告期 */
  endDate: string
  /** 公告日期，可能为空 */
  annDate?: string | null
  /** 对齐后的交易日 */
  alignDate?: string | null
  /** 指标值，key 为 metrics 入参里的字段名（snake_case） */
  values: Record<string, number | null>
}

/** 单只股票图表聚合数据 */
export interface StockChartData {
  basic: StockBasicItem
  /** 生效的查询起始日期 yyyy-MM-dd */
  startDate: string
  /** 生效的查询结束日期 yyyy-MM-dd */
  endDate: string
  /** 生效的落位口径：END / ANN */
  indicatorDateType: string
  /** 生效的指标字段列表 */
  metrics: string[]
  /** 股价基准序列（按 trade_date 升序，不复权收盘价） */
  priceSeries: StockPricePoint[]
  /** 分红送股事件点 */
  dividends: StockDividendPoint[]
  /** 历史股东户数 */
  shareholders: StockShareholderPoint[]
  /** 财务关键指标 */
  indicators: StockIndicatorPoint[]
}

/** 图表聚合查询参数 */
export interface StockChartParams {
  /** 股票代码，支持不带后缀或带后缀（600519 / 600519.SH，大小写不敏感） */
  tsCode: string
  /** 起始日期 yyyy-MM-dd；不传默认 endDate 往前 3 年 */
  startDate?: string
  /** 结束日期 yyyy-MM-dd；不传默认今天 */
  endDate?: string
  /** 关键指标字段，逗号分隔（最多 20 个）；不传默认 eps,roe,netprofit_yoy,debt_to_assets */
  metrics?: string
  /** 股东户数/关键指标的落位口径：END（默认）按报告期末 / ANN 按公告日 */
  indicatorDateType?: 'END' | 'ANN'
}

/**
 * 查询单只股票图表聚合数据（股价基准 + 分红 + 股东户数 + 关键指标）
 * GET /api/v2/reptile/stock/chart
 */
export function fetchStockChart(
  params: StockChartParams,
  signal?: AbortSignal,
): Promise<StockChartData> {
  return httpGet<StockChartData>('/v2/reptile/stock/chart', params, signal)
}
