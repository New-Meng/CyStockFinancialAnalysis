import type { EChartsCoreOption } from 'echarts/core'
import type {
  StockChartData,
  StockDividendPoint,
  StockPricePoint,
  StockStatementRow,
  StockStatementsData,
} from '../../api/stock'
import {
  STOCK_CHART_AXES,
  STOCK_CHART_METRICS,
  type StockChartAxisKey,
  type StockChartGroupKey,
  type StockChartMetricConfig,
  type StockReportType,
} from '../../constants/stockChart'

interface SeriesEntry {
  metric: StockChartMetricConfig
  /** 与所在图表 X 轴分类等长的数值数组，缺失位置为 null（保证 axis tooltip 能对齐所有系列） */
  data: Array<number | null>
}

interface TooltipParam {
  axisValue?: string
  dataIndex?: number
}

/** 拆分后的三张图表 option：日线在上、季度指标居中、分红送股在下，无数据的图表为 null */
export interface StockChartOptions {
  daily: EChartsCoreOption | null
  quarterly: EChartsCoreOption | null
  dividend: EChartsCoreOption | null
}

/** 数字展示：千分位 + 最多两位小数（tooltip 用） */
function formatValue(value: number): string {
  if (!Number.isFinite(value)) return '-'
  return value.toLocaleString('zh-CN', { maximumFractionDigits: 2 })
}

/** Y 轴刻度缩写：≥1 亿显示「亿」，≥1 万显示「万」 */
function formatCompactAxis(value: number): string {
  const abs = Math.abs(value)
  if (abs >= 1e8) return `${Number((value / 1e8).toFixed(2))}亿`
  if (abs >= 1e4) return `${Number((value / 1e4).toFixed(1))}万`
  return String(value)
}

/** 财报数据来源 → statements 接口对应列表字段 */
const STATEMENT_LIST_KEY: Record<
  'income' | 'balance' | 'cashflow',
  'incomeStatements' | 'balanceSheets' | 'cashflowStatements'
> = {
  income: 'incomeStatements',
  balance: 'balanceSheets',
  cashflow: 'cashflowStatements',
}

/** 数值转换 + 倍率缩放；空值 / 非数字返回 null */
function toScaled(raw: unknown, scale: number): number | null {
  if (raw === null || raw === undefined || raw === '') return null
  const num = typeof raw === 'number' ? raw : Number(raw)
  if (!Number.isFinite(num)) return null
  return Number((num * scale).toFixed(4))
}

/** 日期规整为 yyyy-MM-dd（兼容后端 / 上游的 yyyyMMdd） */
function normalizeDate(value?: string | null): string | null {
  if (!value) return null
  const trimmed = value.trim()
  if (!trimmed) return null
  if (/^\d{8}$/.test(trimmed)) {
    return `${trimmed.slice(0, 4)}-${trimmed.slice(4, 6)}-${trimmed.slice(6, 8)}`
  }
  return trimmed
}

/** 报告期末 → 季度标签，如 2024-09-30 → 2024Q3（非标准日期原样展示） */
function formatQuarterLabel(endDate: string): string {
  const match = /^(\d{4})-(\d{2})/.exec(endDate)
  if (!match) return endDate
  const month = Number(match[2])
  if (!Number.isFinite(month) || month < 1 || month > 12) return endDate
  return `${match[1]}Q${Math.ceil(month / 3)}`
}

/**
 * 三大报表按报告类型筛选：
 * - 利润表 / 现金流量表是期间累计数，严格保留 report_type 等于所选口径（1 合并报表 / 2 单季合并）的行；
 * - 资产负债表是时点余额表，不分累计/单季，不按 report_type 过滤（历史库同时有 1/2 时优先取合并报表）；
 * 同一报告期只保留一条。
 */
function pickReportRows(
  rows: StockStatementRow[],
  reportType: StockReportType,
  source: 'income' | 'balance' | 'cashflow',
): StockStatementRow[] {
  const byEndDate = new Map<string, StockStatementRow>()
  rows.forEach((row) => {
    if (!row.end_date) return
    if (source !== 'balance' && String(row.report_type ?? '') !== reportType) return
    const existing = byEndDate.get(row.end_date)
    if (!existing) {
      byEndDate.set(row.end_date, row)
    } else if (
      source === 'balance' &&
      String(existing.report_type ?? '') !== '1' &&
      String(row.report_type ?? '') === '1'
    ) {
      byEndDate.set(row.end_date, row)
    }
  })
  return [...byEndDate.values()]
}

/** 日线指标：以全部交易日为 X 轴，按每日指标逐日取值 */
function collectDailyEntries(data: StockChartData, selectedKeys: string[]): SeriesEntry[] {
  const dates = data.priceSeries.map((item) => item.tradeDate)
  const dateIndex = new Map<string, number>()
  dates.forEach((date, index) => dateIndex.set(date, index))
  const selectedSet = new Set(selectedKeys)
  const entries: SeriesEntry[] = []

  STOCK_CHART_METRICS.forEach((metric) => {
    if (metric.group !== 'daily' || !selectedSet.has(metric.key)) return
    const values: Array<number | null> = new Array(dates.length).fill(null)
    data.priceSeries.forEach((item) => {
      const index = dateIndex.get(item.tradeDate)
      if (index === undefined) return
      const value = toScaled(item[metric.field as keyof StockPricePoint], metric.scale ?? 1)
      if (value !== null) values[index] = value
    })
    if (values.some((value) => value !== null)) entries.push({ metric, data: values })
  })

  return entries
}

/**
 * 季度指标（财务指标 + 三大报表）：X 轴取所选指标涉及的全部报告期（按季度分类），
 * 每个报告期就是一个刻度，稀疏数据不再是"锁在交易日海里点不到"的小点。
 */
function collectQuarterlyChart(
  data: StockChartData,
  statements: StockStatementsData | null | undefined,
  selectedKeys: string[],
  reportType: StockReportType,
): { categories: string[]; entries: SeriesEntry[] } {
  const selectedSet = new Set(selectedKeys)
  const metrics = STOCK_CHART_METRICS.filter(
    (metric) => metric.group === 'quarterly' && selectedSet.has(metric.key),
  )
  const perMetric = new Map<string, Map<string, number>>()
  const allDates = new Set<string>()

  metrics.forEach((metric) => {
    const byDate = new Map<string, number>()
    const scale = metric.scale ?? 1
    const put = (endDate: string | undefined, raw: unknown) => {
      const value = toScaled(raw, scale)
      if (!endDate || value === null) return
      byDate.set(endDate, value)
      allDates.add(endDate)
    }

    if (metric.source === 'indicator') {
      data.indicators.forEach((item) => {
        put(item.endDate, item.values[metric.field])
      })
    } else if (
      metric.source === 'income' ||
      metric.source === 'balance' ||
      metric.source === 'cashflow'
    ) {
      const rows = statements?.[STATEMENT_LIST_KEY[metric.source]] ?? []
      pickReportRows(rows, reportType, metric.source).forEach((row) => {
        put(row.end_date, row[metric.field])
      })
    }
    perMetric.set(metric.key, byDate)
  })

  const categories = [...allDates].sort()
  const entries: SeriesEntry[] = []
  metrics.forEach((metric) => {
    const byDate = perMetric.get(metric.key)
    if (!byDate || byDate.size === 0) return
    const values = categories.map((date) => byDate.get(date) ?? null)
    entries.push({ metric, data: values })
  })
  return { categories, entries }
}

/** 分红送股事件的日期：优先除权除息日，再退回股权登记日 / 原始日期 / 对齐交易日 / 报告期 */
function dividendEventDate(item: StockDividendPoint): string | null {
  return (
    normalizeDate(item.exDate) ??
    normalizeDate(item.recordDate) ??
    normalizeDate(item.rawDate) ??
    normalizeDate(item.alignDate) ??
    normalizeDate(item.endDate)
  )
}

/**
 * 分红送股：独立图表，X 轴只放分红送股事件日（按日期升序，每个事件一个分类），
 * 每个事件都能整格触发 tooltip / 点击，柱宽也更宽。
 */
function collectDividendChart(
  data: StockChartData,
  selectedKeys: string[],
): { categories: string[]; entries: SeriesEntry[] } {
  const selectedSet = new Set(selectedKeys)
  const metrics = STOCK_CHART_METRICS.filter(
    (metric) => metric.group === 'dividend' && selectedSet.has(metric.key),
  )
  const perMetric = new Map<string, Map<string, number>>()
  const allDates = new Set<string>()

  data.dividends.forEach((item) => {
    const date = dividendEventDate(item)
    if (!date) return
    metrics.forEach((metric) => {
      const value = toScaled(item[metric.field as keyof StockDividendPoint], metric.scale ?? 1)
      if (value === null) return
      const byDate = perMetric.get(metric.key) ?? new Map<string, number>()
      // 同一事件日同指标出现多条时累加，避免互相覆盖
      const merged = Number(((byDate.get(date) ?? 0) + value).toFixed(4))
      byDate.set(date, merged)
      perMetric.set(metric.key, byDate)
      allDates.add(date)
    })
  })

  const categories = [...allDates].sort()
  const entries: SeriesEntry[] = []
  metrics.forEach((metric) => {
    const byDate = perMetric.get(metric.key)
    if (!byDate || byDate.size === 0) return
    const values = categories.map((date) => byDate.get(date) ?? null)
    entries.push({ metric, data: values })
  })
  return { categories, entries }
}

/** 坐标轴配色：柱状图优先，避免轴颜色和柱色不一致 */
const AXIS_COLOR_FALLBACK = '#7c3aed'

/** 左侧留白：1 条左轴刻度 + 轴名称 */
const LEFT_MARGIN = 54
/** 右侧基础留白 */
const RIGHT_MARGIN_BASE = 16
/** 每条右侧错位轴占的宽度（刻度文字 + 间距） */
const RIGHT_AXIS_WIDTH = 58
/** 顶部留白（Y 轴名称） */
const TOP_MARGIN = 38
/** 底部留白：日期刻度文字 + 缩放滑块（每张图都有独立滑块） */
const BOTTOM_MARGIN_WITH_SLIDER = 54

interface ChartPlan {
  key: StockChartGroupKey
  /** X 轴分类（交易日 / 报告期末 / 分红送股事件日），有序且唯一 */
  categories: string[]
  entries: SeriesEntry[]
  /** X 轴刻度展示文案 */
  axisLabel?: (value: string) => string
  /** tooltip 标题文案 */
  tooltipTitle?: (value: string) => string
  /** 柱状图最大宽度 */
  barMaxWidth?: number
  /** 缩放最小跨度 */
  zoomMinSpan?: number
}

/**
 * 生成单张图的 option（三张图结构一致：独立 X 轴分类 + 独立缩放 + 按单位分 Y 轴）
 */
function buildChartOption(plan: ChartPlan): EChartsCoreOption {
  const categoryIndex = new Map<string, number>()
  plan.categories.forEach((category, index) => categoryIndex.set(category, index))

  // 按指标出现顺序收集用到的 Y 轴，并确定右侧错位轴数量
  const axisOrder: StockChartAxisKey[] = []
  const axisColor = new Map<StockChartAxisKey, string>()
  plan.entries.forEach(({ metric }) => {
    if (!axisOrder.includes(metric.axis)) axisOrder.push(metric.axis)
    if (!axisColor.has(metric.axis)) axisColor.set(metric.axis, metric.color)
  })
  const rightAxisCount = Math.max(axisOrder.length - 1, 0)
  const rightMargin = RIGHT_MARGIN_BASE + rightAxisCount * RIGHT_AXIS_WIDTH

  const yAxis: Record<string, unknown>[] = []
  let rightAxisUsed = 0
  axisOrder.forEach((axisKey, axisIndex) => {
    const axis = STOCK_CHART_AXES[axisKey]
    const color = axisColor.get(axisKey) ?? AXIS_COLOR_FALLBACK
    const position = axisIndex === 0 ? 'left' : 'right'
    const offset = position === 'right' ? rightAxisUsed++ * RIGHT_AXIS_WIDTH : 0
    yAxis.push({
      type: 'value',
      name: axis.unit,
      position,
      offset,
      scale: !axis.zeroBase,
      alignTicks: true,
      nameTextStyle: { color, fontSize: 12, fontWeight: 500, padding: [0, 0, 4, 0] },
      axisLine: { show: true, lineStyle: { color } },
      axisTick: { show: false },
      axisLabel: {
        color,
        fontSize: 11,
        formatter: axis.compact ? (value: number) => formatCompactAxis(value) : undefined,
      },
      splitLine: {
        show: axisIndex === 0,
        lineStyle: { color: '#f0ebfa', type: 'dashed' },
      },
    })
  })

  const series: Record<string, unknown>[] = plan.entries.map(({ metric, data: values }) => {
    const yAxisIndex = axisOrder.indexOf(metric.axis)
    const common = {
      name: metric.label,
      yAxisIndex,
      data: values,
      emphasis: { focus: 'series' },
    }
    if (metric.chartType === 'bar') {
      return {
        ...common,
        type: 'bar',
        barMaxWidth: plan.barMaxWidth ?? 10,
        itemStyle: { color: metric.color, borderRadius: [3, 3, 0, 0], opacity: 0.86 },
        z: 1,
      }
    }
    return {
      ...common,
      type: 'line',
      smooth: false,
      showSymbol: Boolean(metric.sparse),
      symbol: 'circle',
      symbolSize: 7,
      connectNulls: true,
      lineStyle: { width: 2, color: metric.color },
      itemStyle: { color: metric.color },
      z: 2,
    }
  })

  const dataZoom: Record<string, unknown>[] = [
    {
      type: 'inside',
      xAxisIndex: 0,
      start: 0,
      end: 100,
      minValueSpan: plan.zoomMinSpan ?? 5,
    },
    {
      type: 'slider',
      xAxisIndex: 0,
      height: 18,
      bottom: 12,
      start: 0,
      end: 100,
      borderColor: 'transparent',
      backgroundColor: '#f6f3fd',
      fillerColor: 'rgba(168, 85, 247, 0.16)',
      handleStyle: { color: '#a855f7', borderColor: '#a855f7' },
      moveHandleStyle: { color: '#c4b5fd' },
      dataBackground: {
        lineStyle: { color: '#c4b5fd' },
        areaStyle: { color: 'rgba(196, 181, 253, 0.25)' },
      },
      selectedDataBackground: {
        lineStyle: { color: '#a855f7' },
        areaStyle: { color: 'rgba(168, 85, 247, 0.22)' },
      },
      textStyle: { color: '#8c869c', fontSize: 11 },
    },
  ]

  return {
    animationDuration: 400,
    color: STOCK_CHART_METRICS.map((metric) => metric.color),
    axisPointer: {
      lineStyle: { color: '#c4b5fd', width: 1, type: 'dashed' },
    },
    grid: {
      left: LEFT_MARGIN,
      right: rightMargin,
      top: TOP_MARGIN,
      bottom: BOTTOM_MARGIN_WITH_SLIDER,
      outerBoundsMode: 'none',
    },
    tooltip: {
      trigger: 'axis',
      confine: true,
      backgroundColor: 'rgba(255, 255, 255, 0.97)',
      borderColor: '#ede7fa',
      borderWidth: 1,
      padding: [10, 14],
      textStyle: { color: '#3b2f55', fontSize: 12 },
      extraCssText: 'box-shadow: 0 6px 20px rgba(124, 58, 237, 0.14); border-radius: 10px;',
      formatter: (params: unknown) => {
        const list = (Array.isArray(params) ? params : [params]) as TooltipParam[]
        const first = list[0]
        const rawValue = first?.axisValue ?? ''
        const dataIndex = first?.dataIndex ?? categoryIndex.get(rawValue)
        if (dataIndex === undefined) return ''
        const title = plan.tooltipTitle ? plan.tooltipTitle(rawValue) : rawValue

        const rows = plan.entries
          .map(({ metric, data: values }) => {
            const value = values[dataIndex]
            if (value === null || value === undefined) return ''
            const label =
              plan.key === 'daily' ? metric.label : `${metric.tableLabel} · ${metric.label}`
            return (
              `<div style="display:flex;align-items:flex-start;gap:18px;justify-content:space-between;line-height:22px">` +
              `<span style="display:inline-flex;align-items:center;gap:6px;min-width:0;white-space:normal">` +
              `<span style="flex:none;display:inline-block;width:8px;height:8px;border-radius:50%;background:${metric.color}"></span>` +
              `${label}</span>` +
              `<span style="flex:none;font-weight:600;color:#4c1d95">${formatValue(value)} ${metric.unit}</span>` +
              `</div>`
            )
          })
          .filter(Boolean)
          .join('')
        // 该分类下没有本组指标数据时不展示 tooltip（避免出现空白浮层）
        if (!rows) return ''
        return `<div style="min-width:200px;max-width:380px"><div style="margin-bottom:6px;font-weight:600;color:#4c1d95">${title}</div>${rows}</div>`
      },
    },
    xAxis: {
      type: 'category',
      data: plan.categories,
      boundaryGap: true,
      axisLine: { lineStyle: { color: '#e5def5' } },
      axisTick: { show: false },
      axisLabel: {
        color: '#8c869c',
        fontSize: 11,
        hideOverlap: true,
        formatter: plan.axisLabel,
      },
      splitLine: { show: false },
    },
    yAxis,
    dataZoom,
    series,
  }
}

/**
 * 构建股票详情页的图表 option（拆分为三张完全独立的图表）
 *
 * - 日线图：每日指标（行情 / 估值 / 股本市值），X 轴为交易日
 * - 季度指标图：财务指标 + 三大报表，X 轴按报告期（季度）分类，每个季度一个刻度，容易 hover / 点击
 * - 分红送股图：分红送股事件独立成图，X 轴只放事件日（除权除息日），柱宽更宽、事件易点中
 * - 三张图各自维护时间轴与缩放（各自带 inside + slider 缩放），左右留白各按自身坐标轴数量计算
 * - 每张图内按单位分 Y 轴（左轴 1 条 + 右轴错位），各组指标勾选互不影响
 * - 利润表 / 现金流量表按 reportType 筛选：'1' 合并报表 / '2' 单季合并；资产负债表是时点余额，不区分口径
 * - 某组所选指标均无数据时对应 option 为 null，由页面展示空态
 */
export function buildStockChartOptions(
  data: StockChartData,
  selected: Record<StockChartGroupKey, string[]>,
  statements?: StockStatementsData | null,
  reportType: StockReportType = '2',
): StockChartOptions {
  const options: StockChartOptions = { daily: null, quarterly: null, dividend: null }

  // 日线：交易日分类轴
  const dailyDates = data.priceSeries.map((item) => item.tradeDate)
  if (dailyDates.length > 0) {
    const entries = collectDailyEntries(data, selected.daily ?? [])
    if (entries.length > 0) {
      options.daily = buildChartOption({
        key: 'daily',
        categories: dailyDates,
        entries,
        zoomMinSpan: 5,
      })
    }
  }

  // 季度指标：报告期分类轴（季度刻度）
  const quarterly = collectQuarterlyChart(
    data,
    statements,
    selected.quarterly ?? [],
    reportType,
  )
  if (quarterly.entries.length > 0) {
    options.quarterly = buildChartOption({
      key: 'quarterly',
      categories: quarterly.categories,
      entries: quarterly.entries,
      axisLabel: formatQuarterLabel,
      tooltipTitle: (value) => {
        const quarter = formatQuarterLabel(value)
        return quarter === value ? value : `${quarter}（${value}）`
      },
      barMaxWidth: 14,
      zoomMinSpan: 4,
    })
  }

  // 分红送股：只放事件日的分类轴，柱宽放大便于点击
  const dividend = collectDividendChart(data, selected.dividend ?? [])
  if (dividend.entries.length > 0) {
    options.dividend = buildChartOption({
      key: 'dividend',
      categories: dividend.categories,
      entries: dividend.entries,
      barMaxWidth: 26,
      zoomMinSpan: 5,
    })
  }

  return options
}
