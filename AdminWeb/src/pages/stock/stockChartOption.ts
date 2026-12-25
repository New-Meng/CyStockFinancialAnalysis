import type { EChartsCoreOption } from 'echarts/core'
import type { StockChartData, StockPricePoint } from '../../api/stock'
import {
  STOCK_CHART_AXES,
  STOCK_CHART_METRICS,
  type StockChartAxisKey,
  type StockChartMetricConfig,
} from '../../constants/stockChart'

interface SeriesEntry {
  metric: StockChartMetricConfig
  /** 与基准交易日序列等长的数值数组，缺失位置为 null（保证 axis tooltip 能对齐所有系列） */
  data: Array<number | null>
}

interface TooltipParam {
  seriesName?: string
  marker?: string
  value?: unknown
  axisValue?: string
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

/**
 * 按指标配置从图表数据里取值，并展开成与基准交易日等长的数组
 * （非每日数据按 alignDate 落到对应交易日，其余位置为 null）
 */
function collectSeriesData(
  data: StockChartData,
  metric: StockChartMetricConfig,
  dateIndex: Map<string, number>,
  length: number,
): Array<number | null> {
  const scale = metric.scale ?? 1
  const values: Array<number | null> = new Array(length).fill(null)

  const put = (date: string | null | undefined, raw: number | null | undefined) => {
    if (!date || raw === null || raw === undefined || !Number.isFinite(raw)) return
    const index = dateIndex.get(date)
    if (index === undefined) return
    values[index] = Number((raw * scale).toFixed(4))
  }

  if (metric.source === 'price') {
    data.priceSeries.forEach((item) => {
      put(item.tradeDate, item[metric.field as keyof StockPricePoint] as number | null | undefined)
    })
  } else if (metric.source === 'dividend') {
    data.dividends.forEach((item) => {
      put(item.alignDate, item[metric.field as keyof typeof item] as number | null | undefined)
    })
  } else if (metric.source === 'shareholder') {
    data.shareholders.forEach((item) => {
      put(item.alignDate, item[metric.field as keyof typeof item] as number | null | undefined)
    })
  } else {
    data.indicators.forEach((item) => {
      put(item.alignDate, item.values[metric.field])
    })
  }

  return values
}

/**
 * 构建股票详情图表的 ECharts option
 *
 * - X 轴：以 priceSeries 的 tradeDate 为基准交易日序列，分红 / 股东户数 / 财务指标按 alignDate 挂到对应交易日
 * - 所有系列的数据数组与 X 轴等长（无数据的位置为 null），保证坐标轴 tooltip 能同时展示所有系列
 * - Y 轴：按单位分组（元 / 元每股 / % / 倍 / 亿元 / 户），选中的指标共享同一分组轴；
 *   第一个分组在左，其余在右并错位排列
 * - 没有行情基准或选中的指标均无数据时返回 null，由页面展示空态
 */
export function buildStockChartOption(
  data: StockChartData,
  selectedKeys: string[],
): EChartsCoreOption | null {
  const dates = data.priceSeries.map((item) => item.tradeDate)
  if (dates.length === 0) return null

  const dateIndex = new Map<string, number>()
  dates.forEach((date, index) => dateIndex.set(date, index))
  const selectedSet = new Set(selectedKeys)

  // 按配置顺序收集有数据的指标系列，同时确定 Y 轴分组顺序
  const axisOrder: StockChartAxisKey[] = []
  const entries: SeriesEntry[] = []
  STOCK_CHART_METRICS.forEach((metric) => {
    if (!selectedSet.has(metric.key)) return
    const values = collectSeriesData(data, metric, dateIndex, dates.length)
    if (!values.some((value) => value !== null)) return
    if (!axisOrder.includes(metric.axis)) axisOrder.push(metric.axis)
    entries.push({ metric, data: values })
  })

  if (entries.length === 0) return null

  // 每个分组轴取该组第一个指标的颜色，便于区分多轴
  const axisColor = new Map<StockChartAxisKey, string>()
  entries.forEach(({ metric }) => {
    if (!axisColor.has(metric.axis)) axisColor.set(metric.axis, metric.color)
  })

  let rightAxisCount = 0
  const yAxis = axisOrder.map((axisKey, index) => {
    const axis = STOCK_CHART_AXES[axisKey]
    const color = axisColor.get(axisKey) ?? '#7c3aed'
    const position = index === 0 ? 'left' : 'right'
    const offset = position === 'right' ? rightAxisCount++ * 56 : 0
    return {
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
        show: index === 0,
        lineStyle: { color: '#f0ebfa', type: 'dashed' },
      },
    }
  })

  const metricByLabel = new Map(STOCK_CHART_METRICS.map((metric) => [metric.label, metric]))
  const hasBar = entries.some(({ metric }) => metric.chartType === 'bar')

  const series = entries.map(({ metric, data: values }) => {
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
        barMaxWidth: 12,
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
      symbolSize: 6,
      connectNulls: true,
      lineStyle: { width: 2, color: metric.color },
      itemStyle: { color: metric.color },
      z: 2,
    }
  })

  return {
    animationDuration: 400,
    color: STOCK_CHART_METRICS.map((metric) => metric.color),
    grid: {
      // 手动预留坐标轴标签空间：左侧给左轴刻度留 56px，右侧按错位轴数量预留
      left: 56,
      right: 20 + rightAxisCount * 56,
      top: 46,
      bottom: 64,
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
      axisPointer: {
        type: 'line',
        lineStyle: { color: '#c4b5fd', width: 1, type: 'dashed' },
      },
      formatter: (params: unknown) => {
        const list = (Array.isArray(params) ? params : [params]) as TooltipParam[]
        if (list.length === 0) return ''
        const date = list[0].axisValue ?? ''
        const rows = list
          .map((item) => {
            const raw = Array.isArray(item.value) ? item.value[1] : item.value
            if (raw === null || raw === undefined || raw === '') return ''
            const value = Number(raw)
            if (!Number.isFinite(value)) return ''
            const metric = item.seriesName ? metricByLabel.get(item.seriesName) : undefined
            const unit = metric?.unit ?? ''
            return (
              `<div style="display:flex;align-items:center;gap:16px;justify-content:space-between;line-height:22px">` +
              `<span style="display:inline-flex;align-items:center;gap:6px">${item.marker ?? ''}${item.seriesName ?? ''}</span>` +
              `<span style="font-weight:600;color:#4c1d95">${formatValue(value)}${unit ? ` ${unit}` : ''}</span>` +
              `</div>`
            )
          })
          .join('')
        if (!rows) return ''
        return `<div style="min-width:180px"><div style="margin-bottom:6px;font-weight:600;color:#4c1d95">${date}</div>${rows}</div>`
      },
    },
    xAxis: {
      type: 'category',
      data: dates,
      boundaryGap: hasBar,
      axisLine: { lineStyle: { color: '#e5def5' } },
      axisTick: { show: false },
      axisLabel: { color: '#8c869c', fontSize: 11, hideOverlap: true },
    },
    yAxis,
    dataZoom: [
      { type: 'inside', start: 0, end: 100, minValueSpan: 5 },
      {
        type: 'slider',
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
    ],
    series,
  }
}
