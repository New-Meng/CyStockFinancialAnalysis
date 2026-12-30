import { useCallback, useEffect, useMemo, useRef, useState, type CSSProperties } from 'react'
import { useParams } from 'react-router-dom'
import { Button, Card, Empty, Result, Select, Tag, Tooltip } from 'antd'
import { ReloadOutlined } from '@ant-design/icons'
import dayjs from 'dayjs'
import EChart from '../../components/echart'
import {
  fetchStockChart,
  type StockChartData,
  type StockIndicatorPoint,
} from '../../api/stock'
import {
  DEFAULT_STOCK_CHART_METRICS,
  QUARTERLY_REPORT_PERIOD_OPTIONS,
  STOCK_CHART_GROUPS,
  STOCK_CHART_INDICATOR_BATCH_SIZE,
  STOCK_CHART_INDICATOR_FIELDS,
  getCurrentQuarterlyReportPeriod,
  getGroupMetricSections,
  getGroupMetrics,
  getMetricHoverText,
  resolveStockMetricScope,
  type QuarterlyReportPeriod,
  type StockChartGroupKey,
  type StockChartMetricConfig,
} from '../../constants/stockChart'
import { STOCK_IS_HS_META, STOCK_LIST_STATUS_META } from '../../constants/stock'
import { formatYmd } from '../../utils/stock'
import { buildStockChartOptions, type StockChartLegendItem } from './stockChartOption'

/** 详情页图表默认起始日期（结束日期取当天） */
const DEFAULT_CHART_START_DATE = '2015-01-01'

/**
 * 请求图表聚合数据：季度指标取自指标表（stock_financial_indicator_v2）与后端按报告期关联的
 * 利润表 / 现金流量表字段（归母净利润、营业总收入、经营活动现金流净额、净现比），
 * 单次 chart 接口最多接受 20 个 metrics，字段超过上限时按批并发请求，再按报告期合并 indicators。
 */
async function fetchChartData(
  tsCode: string,
  startDate: string,
  endDate: string,
  signal: AbortSignal,
): Promise<StockChartData> {
  const fields = STOCK_CHART_INDICATOR_FIELDS.split(',').filter(Boolean)
  const batches: string[][] = []
  for (let i = 0; i < fields.length; i += STOCK_CHART_INDICATOR_BATCH_SIZE) {
    batches.push(fields.slice(i, i + STOCK_CHART_INDICATOR_BATCH_SIZE))
  }
  const results = await Promise.all(
    batches.map((batch) =>
      fetchStockChart(
        {
          tsCode,
          startDate,
          endDate,
          metrics: batch.join(','),
        },
        signal,
      ),
    ),
  )
  const [first] = results
  if (!first) throw new Error('未请求任何财务指标字段')
  if (results.length === 1) return first

  const byEndDate = new Map<string, StockIndicatorPoint>()
  results.forEach((result) => {
    result.indicators.forEach((item) => {
      const existed = byEndDate.get(item.endDate)
      if (existed) {
        existed.values = { ...existed.values, ...item.values }
      } else {
        byEndDate.set(item.endDate, { ...item, values: { ...item.values } })
      }
    })
  })
  return {
    ...first,
    metrics: fields,
    indicators: [...byEndDate.values()].sort((a, b) => a.endDate.localeCompare(b.endDate)),
  }
}

/** 默认指标选择（深拷贝，避免修改常量对象） */
function createDefaultSelection(): Record<StockChartGroupKey, string[]> {
  return {
    daily: [...DEFAULT_STOCK_CHART_METRICS.daily],
    quarterly: [...DEFAULT_STOCK_CHART_METRICS.quarterly],
    dividend: [...DEFAULT_STOCK_CHART_METRICS.dividend],
  }
}

interface InfoItemProps {
  label: string
  value?: string | null
  /** 跨两列展示（实控人等长文本） */
  wide?: boolean
  /** 以标签样式展示（企业性质） */
  badge?: boolean
}

function InfoItem({ label, value, wide, badge }: InfoItemProps) {
  const text = value || '-'
  return (
    <div className={`stock-info__item${wide ? ' stock-info__item--wide' : ''}`}>
      <span className="stock-info__label">{label}</span>
      {badge && value ? (
        <Tooltip title={value} placement="topLeft">
          <span className="stock-info__badge">{value}</span>
        </Tooltip>
      ) : (
        <Tooltip title={value || undefined} placement="topLeft">
          <span className="stock-info__value">{text}</span>
        </Tooltip>
      )}
    </div>
  )
}

/**
 * 股票详情页（/stock/detail/:tsCode，不在左侧菜单展示）
 *
 * 布局：
 *  - 左上：公司基本信息（行业、企业性质、上市日期等）
 *  - 左下：图表指标选择（日线 / 季度指标 / 分红送股三组，单击展示、再次单击隐藏）
 *  - 右侧：三张独立的 ECharts 图表，纵向通栏铺满（日线在上、季度指标居中、分红送股在下，各自独立时间轴与缩放）
 *  - 图表数据只调用 /stock/chart（季度指标来自 fina_indicator_v2 + 后端关联的三大报表字段），不再调用 /stock/statements
 */
export default function StockDetail() {
  const { tsCode = '' } = useParams<{ tsCode: string }>()
  const [data, setData] = useState<StockChartData | null>(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [selected, setSelected] = useState<Record<StockChartGroupKey, string[]>>(
    createDefaultSelection,
  )
  // 季度图报告期筛选：默认当前季度对应的报告期（全部 / 一季报 / 中报 / 三季报 / 年报）
  const [quarterlyPeriod, setQuarterlyPeriod] = useState<QuarterlyReportPeriod>(() =>
    getCurrentQuarterlyReportPeriod(),
  )
  // 请求序号：切换股票时避免慢响应覆盖新结果
  const requestSeq = useRef(0)
  // 取消控制器：新请求发起 / 组件卸载时取消上一次未完成的请求
  const abortRef = useRef<AbortController | null>(null)

  const loadChart = useCallback(async (code: string) => {
    if (!code) {
      setError('缺少股票代码')
      return
    }
    abortRef.current?.abort()
    const controller = new AbortController()
    abortRef.current = controller
    const seq = ++requestSeq.current
    setLoading(true)
    setError(null)
    try {
      // 一次性把季度指标（成长 / 每股 / 盈利能力 / 营运能力 / 偿债能力）都取回来，后续点击切换指标无需重新请求
      // 默认查询区间：2015-01-01 至今（后端不传时默认近 3 年）
      // 财务三大报表不再参与图表，无需再调用 /stock/statements
      const startDate = DEFAULT_CHART_START_DATE
      const endDate = dayjs().format('YYYY-MM-DD')
      const chartResult = await fetchChartData(code, startDate, endDate, controller.signal)
      if (seq !== requestSeq.current) return
      setData(chartResult)
      // 默认季度指标含行业口径专属项（如销售毛利率仅普通行业有），加载后按当前口径剔除不可用项
      const scope = resolveStockMetricScope(chartResult.basic.industry)
      const availableKeys = new Set(getGroupMetrics('quarterly', scope).map((metric) => metric.key))
      setSelected((prev) => {
        const quarterly = prev.quarterly.filter((key) => availableKeys.has(key))
        return quarterly.length === prev.quarterly.length ? prev : { ...prev, quarterly }
      })
    } catch (err) {
      if (seq !== requestSeq.current || controller.signal.aborted) return
      setError(err instanceof Error ? err.message : '查询股票详情数据失败')
    } finally {
      if (seq === requestSeq.current) setLoading(false)
    }
  }, [])

  useEffect(() => {
    // 切换股票时清空旧数据并重置指标选择、报告期筛选，避免短暂展示上一只股票的信息
    setData(null)
    setSelected(createDefaultSelection())
    setQuarterlyPeriod(getCurrentQuarterlyReportPeriod())
    void loadChart(tsCode)
    // 组件卸载（或开发环境 StrictMode 模拟卸载）时取消在途请求，避免重复请求
    return () => {
      abortRef.current?.abort()
    }
  }, [tsCode, loadChart])

  const toggleMetric = (group: StockChartGroupKey, key: string) => {
    setSelected((prev) => {
      const current = prev[group]
      const next = current.includes(key)
        ? current.filter((item) => item !== key)
        : [...current, key]
      return { ...prev, [group]: next }
    })
  }

  // 日线、季度指标、分红送股三张图各自的 option（无数据的图返回 null）与图例
  const chartOptions = useMemo(
    () =>
      data
        ? buildStockChartOptions(data, selected, quarterlyPeriod)
        : {
            daily: null,
            quarterly: null,
            dividend: null,
            legends: { daily: [], quarterly: [], dividend: [] },
          },
    [data, selected, quarterlyPeriod],
  )

  // 首次加载 / 失败重试：整页状态
  if (!data) {
    if (error) {
      return (
        <div className="stock-detail-page">
          <Card className="page-card stock-detail-state">
            <Result
              status="warning"
              title="股票数据加载失败"
              subTitle={error}
              extra={
                <Button
                  type="primary"
                  icon={<ReloadOutlined />}
                  loading={loading}
                  onClick={() => void loadChart(tsCode)}
                >
                  重新加载
                </Button>
              }
            />
          </Card>
        </div>
      )
    }
    return (
      <div className="stock-detail-page">
        <Card className="page-card" loading />
      </div>
    )
  }

  const { basic } = data
  // 行业口径：银行 / 金融 / 保险使用金融指标集（ROA 取 roa_dp），其余使用普通行业指标集（ROA 取 roa）
  const metricScope = resolveStockMetricScope(basic.industry)
  const metricScopeLabel = metricScope === 'financial' ? '银行金融保险口径' : '普通行业口径'
  const renderMetricChip = (metric: StockChartMetricConfig, showTableLabel: boolean) => {
    const active = selected[metric.group].includes(metric.key)
    return (
      <Tooltip key={metric.key} title={getMetricHoverText(metric)} placement="top" mouseEnterDelay={0.1}>
        <button
          type="button"
          className={`stock-metric-chip${active ? ' stock-metric-chip--active' : ''}`}
          style={{ '--metric-color': metric.color } as CSSProperties}
          aria-pressed={active}
          aria-label={getMetricHoverText(metric)}
          onClick={() => toggleMetric(metric.group, metric.key)}
        >
          <span className="stock-metric-chip__dot" />
          {showTableLabel ? (
            <span className="stock-metric-chip__table">{metric.tableLabel}</span>
          ) : null}
          <span className="stock-metric-chip__label">{metric.label}</span>
        </button>
      </Tooltip>
    )
  }
  const statusMeta = basic.listStatus ? STOCK_LIST_STATUS_META[basic.listStatus] : undefined
  const isHsMeta = basic.isHs ? STOCK_IS_HS_META[basic.isHs] : undefined
  const hasPrice = data.priceSeries.length > 0
  const hasChart = Boolean(chartOptions.daily || chartOptions.quarterly || chartOptions.dividend)
  // 已选季度指标但当前报告期无数据时，仍保留季度图区域与报告期下拉，避免控件消失无法切回
  const showQuarterlyPane =
    Boolean(chartOptions.quarterly) || (selected.quarterly.length > 0 && hasChart)
  const selectedCount =
    selected.daily.length + selected.quarterly.length + selected.dividend.length
  const emptyText = !hasPrice
    ? '暂无行情数据'
    : selectedCount === 0
      ? '请选择要展示的指标'
      : '所选指标暂无数据'
  const emptyDescription = !hasPrice
    ? '该股票暂无每日指标数据，请先同步每日指标、分红送股、财务指标等数据'
    : undefined
  /** 图上方图例：颜色圆点与图表线条/柱子颜色一致，悬浮展示指标全称/口径 */
  const renderPaneLegend = (items: StockChartLegendItem[]) => (
    <div className="stock-chart__pane-legend">
      {items.map((item) => {
        const hoverText = item.fullName ? `${item.label}（${item.fullName}）` : item.label
        return (
          <Tooltip key={item.key} title={hoverText} placement="top">
            <span className="stock-chart__legend-item">
              <span
                className="stock-chart__legend-dot"
                style={{ backgroundColor: item.color }}
              />
              {item.label}
            </span>
          </Tooltip>
        )
      })}
    </div>
  )

  return (
    <div className="stock-detail-page">
      <div className="stock-detail-grid">
        {/* 左上：公司基本信息 */}
        <Card className="stock-detail-card stock-info-card" variant="borderless">
          <div className="stock-info__head">
            <div className="stock-info__title-row">
              <span className="stock-info__name">{basic.name}</span>
              <span className="stock-info__code">{basic.tsCode}</span>
              {statusMeta ? (
                <Tag color={statusMeta.color} className="stock-info__status">
                  {statusMeta.label}
                </Tag>
              ) : null}
            </div>
            {basic.fullname || basic.enname ? (
              <div className="stock-info__sub" title={basic.fullname ?? basic.enname ?? undefined}>
                {basic.fullname || basic.enname}
              </div>
            ) : null}
          </div>

          <div className="stock-info__grid">
            <InfoItem label="所属行业" value={basic.industry} />
            <InfoItem label="企业性质" value={basic.actEntType} badge />
            <InfoItem label="上市日期" value={formatYmd(basic.listDate)} />
            <InfoItem label="所属地区" value={basic.area} />
            <InfoItem label="市场板块" value={basic.market} />
            <InfoItem label="沪深港通" value={isHsMeta?.label ?? basic.isHs} />
            <InfoItem label="实控人" value={basic.actName} wide />
            {basic.delistDate ? (
              <InfoItem label="退市日期" value={formatYmd(basic.delistDate)} />
            ) : null}
          </div>
        </Card>

        {/* 左下：图表指标选择 */}
        <Card className="stock-detail-card stock-metrics-card" variant="borderless">
          <div className="stock-metrics__head">
            <span className="stock-metrics__title">图表指标</span>
            <span className="stock-metrics__hint">
              点击指标展示，再次点击隐藏 · 已选 {selectedCount}
            </span>
          </div>
          <div className="stock-metrics__groups">
            {STOCK_CHART_GROUPS.map((group) => {
              const isQuarterly = group.key === 'quarterly'
              const metrics = getGroupMetrics(group.key, metricScope)
              const sections = isQuarterly ? getGroupMetricSections(group.key, metricScope) : []
              const activeKeys = selected[group.key]
              return (
                <div
                  className={`stock-metrics__group stock-metrics__group--${group.key}`}
                  key={group.key}
                >
                  <div className="stock-metrics__group-head">
                    <span className={`stock-metrics__group-tag stock-metrics__group-tag--${group.key}`}>
                      {group.label}
                    </span>
                    {isQuarterly ? (
                      <Tooltip title="按股票所属行业自动切换：银行 / 保险 / 证券 / 多元金融等使用金融口径（ROA 取 roa_dp），其余行业使用普通行业口径（ROA 取 roa）；净资产收益率统一取 roe_dt（扣非口径）">
                        <span className="stock-metrics__scope-tag">{metricScopeLabel}</span>
                      </Tooltip>
                    ) : null}
                    <span className="stock-metrics__group-desc">
                      {group.description} · 已选 {activeKeys.length}/{metrics.length}
                    </span>
                  </div>
                  {isQuarterly ? (
                    <div className="stock-metrics__sections">
                      {sections.map((section) => (
                        <div className="stock-metrics__section" key={section.label}>
                          <div className="stock-metrics__section-title">
                            <span>{section.label}</span>
                            <em>{section.metrics.length}</em>
                          </div>
                          <div className="stock-metrics__list">
                            {section.metrics.map((metric) => renderMetricChip(metric, false))}
                          </div>
                        </div>
                      ))}
                    </div>
                  ) : (
                    <div className="stock-metrics__list">
                      {metrics.map((metric) => renderMetricChip(metric, true))}
                    </div>
                  )}
                </div>
              )
            })}
          </div>
          <div className="stock-metrics__tip">
            日线指标在最上方，季度指标居中（成长 / 每股 / 盈利能力 / 营运能力 / 偿债能力五组，按报告期分季度刻度；归母净利润、营业总收入、经营活动现金流净额、净现比由后端按报告期关联利润表与现金流量表实时计算；普通行业与银行金融保险展示不同指标集），分红送股在最下方（按事件日独立成图，分红率 / 分红金额取指标表衍生列，需先跑衍生指标任务回填） · 三张图各自独立时间轴与缩放
          </div>
        </Card>

        {/* 右侧：ECharts 图表 */}
        <Card className="stock-detail-card stock-chart-card" variant="borderless">
          <div className="stock-chart__head">
            <div className="stock-chart__title-wrap">
              <span className="stock-chart__title">行情走势</span>
              <span className="stock-chart__range">
                {data.startDate} ~ {data.endDate}
              </span>
            </div>
            <span className="stock-chart__meta">
              共 {data.priceSeries.length} 个交易日 · 三图各自独立缩放 · 季度指标按报告期、分红送股按事件日落位
            </span>
          </div>
          <div className="stock-chart__body">
            {hasChart ? (
              <>
                {chartOptions.daily ? (
                  <div className="stock-chart__pane stock-chart__pane--daily">
                    <div className="stock-chart__pane-head">
                      <div className="stock-chart__pane-title">日线指标 · 交易日</div>
                      {renderPaneLegend(chartOptions.legends.daily)}
                    </div>
                    <div className="stock-chart__pane-chart">
                      <EChart
                        option={chartOptions.daily}
                        loading={loading}
                        ariaLabel={`${basic.name} 日线指标走势图`}
                      />
                    </div>
                  </div>
                ) : null}
                {showQuarterlyPane ? (
                  <div className="stock-chart__pane stock-chart__pane--quarterly">
                    <div className="stock-chart__pane-head">
                      <div className="stock-chart__pane-title">
                        季度指标 · 报告期（横轴按季度）
                      </div>
                      {chartOptions.quarterly
                        ? renderPaneLegend(chartOptions.legends.quarterly)
                        : null}
                      <div className="stock-chart__pane-tools">
                        <span className="stock-chart__pane-tools-label">报告期</span>
                        <Select
                          size="small"
                          className="stock-chart__period-select"
                          value={quarterlyPeriod}
                          options={QUARTERLY_REPORT_PERIOD_OPTIONS}
                          onChange={(value: QuarterlyReportPeriod) => setQuarterlyPeriod(value)}
                          aria-label="季度指标报告期筛选"
                          popupMatchSelectWidth={false}
                        />
                      </div>
                    </div>
                    <div className="stock-chart__pane-chart">
                      {chartOptions.quarterly ? (
                        <EChart
                          option={chartOptions.quarterly}
                          loading={loading}
                          ariaLabel={`${basic.name} 季度指标走势图`}
                        />
                      ) : (
                        <div className="stock-chart__pane-empty">
                          该报告期暂无数据
                          {quarterlyPeriod === 'all' ? '' : '，可切换其他报告期查看'}
                        </div>
                      )}
                    </div>
                  </div>
                ) : null}
                {chartOptions.dividend ? (
                  <div className="stock-chart__pane stock-chart__pane--dividend">
                    <div className="stock-chart__pane-head">
                      <div className="stock-chart__pane-title">分红送股 · 除权除息日</div>
                      {renderPaneLegend(chartOptions.legends.dividend)}
                    </div>
                    <div className="stock-chart__pane-chart">
                      <EChart
                        option={chartOptions.dividend}
                        loading={loading}
                        ariaLabel={`${basic.name} 分红送股走势图`}
                      />
                    </div>
                  </div>
                ) : null}
              </>
            ) : (
              <div className="stock-chart__empty">
                <Empty
                  image={Empty.PRESENTED_IMAGE_SIMPLE}
                  description={
                    <div className="stock-chart__empty-desc">
                      <div>{emptyText}</div>
                      {emptyDescription ? (
                        <div className="stock-chart__empty-sub">{emptyDescription}</div>
                      ) : null}
                    </div>
                  }
                />
              </div>
            )}
          </div>
        </Card>
      </div>
    </div>
  )
}
