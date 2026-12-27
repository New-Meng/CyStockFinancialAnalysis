import { useCallback, useEffect, useMemo, useRef, useState, type CSSProperties } from 'react'
import { useParams } from 'react-router-dom'
import { Button, Card, Empty, Result, Switch, Tag, Tooltip } from 'antd'
import { ReloadOutlined } from '@ant-design/icons'
import dayjs from 'dayjs'
import EChart from '../../components/echart'
import {
  fetchStockChart,
  fetchStockStatements,
  type StockChartData,
  type StockStatementsData,
} from '../../api/stock'
import {
  DEFAULT_STOCK_CHART_METRICS,
  STOCK_CHART_GROUPS,
  STOCK_CHART_INDICATOR_FIELDS,
  getGroupMetrics,
  type StockChartGroupKey,
  type StockReportType,
} from '../../constants/stockChart'
import { STOCK_IS_HS_META, STOCK_LIST_STATUS_META } from '../../constants/stock'
import { formatYmd } from '../../utils/stock'
import { buildStockChartOptions } from './stockChartOption'

/** 详情页图表默认起始日期（结束日期取当天） */
const DEFAULT_CHART_START_DATE = '2015-01-01'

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
 * 四宫格布局：
 *  - 左上：公司基本信息（行业、企业性质、上市日期等）
 *  - 右上：图表指标选择（日线 / 季度指标 / 分红送股三组，单击展示、再次单击隐藏）
 *  - 左下：预留区域
 *  - 右下：三张独立的 ECharts 图表（日线在上、季度指标居中、分红送股在下，各自独立时间轴与缩放）
 */
export default function StockDetail() {
  const { tsCode = '' } = useParams<{ tsCode: string }>()
  const [data, setData] = useState<StockChartData | null>(null)
  const [statements, setStatements] = useState<StockStatementsData | null>(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [selected, setSelected] = useState<Record<StockChartGroupKey, string[]>>(
    createDefaultSelection,
  )
  // 利润表 / 现金流量表报告类型：默认关闭 → '2' 单季合并，打开 → '1' 合并报表（资产负债表不区分口径）
  const [reportType, setReportType] = useState<StockReportType>('2')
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
      // 一次性把指标类指标都取回来，后续点击切换指标无需重新请求
      // 默认查询区间：2015-01-01 至今（后端不传时默认近 3 年）
      // 三大报表与图表接口并行请求，用于月线级别的利润表 / 资产负债表 / 现金流量表指标
      const startDate = DEFAULT_CHART_START_DATE
      const endDate = dayjs().format('YYYY-MM-DD')
      const [chartResult, statementResult] = await Promise.all([
        fetchStockChart(
          {
            tsCode: code,
            startDate,
            endDate,
            metrics: STOCK_CHART_INDICATOR_FIELDS,
          },
          controller.signal,
        ),
        fetchStockStatements({ tsCode: code, startDate, endDate }, controller.signal),
      ])
      if (seq !== requestSeq.current) return
      setData(chartResult)
      setStatements(statementResult)
    } catch (err) {
      if (seq !== requestSeq.current || controller.signal.aborted) return
      setError(err instanceof Error ? err.message : '查询股票详情数据失败')
    } finally {
      if (seq === requestSeq.current) setLoading(false)
    }
  }, [])

  useEffect(() => {
    // 切换股票时清空旧数据并重置指标选择，避免短暂展示上一只股票的信息
    setData(null)
    setStatements(null)
    setSelected(createDefaultSelection())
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

  // 日线、季度指标、分红送股三张图各自的 option（无数据的图返回 null）
  const chartOptions = useMemo(
    () =>
      data
        ? buildStockChartOptions(data, selected, statements, reportType)
        : { daily: null, quarterly: null, dividend: null },
    [data, selected, statements, reportType],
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
  const statusMeta = basic.listStatus ? STOCK_LIST_STATUS_META[basic.listStatus] : undefined
  const isHsMeta = basic.isHs ? STOCK_IS_HS_META[basic.isHs] : undefined
  const hasPrice = data.priceSeries.length > 0
  const hasChart = Boolean(chartOptions.daily || chartOptions.quarterly || chartOptions.dividend)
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

        {/* 右上：图表指标选择 */}
        <Card className="stock-detail-card stock-metrics-card" variant="borderless">
          <div className="stock-metrics__head">
            <span className="stock-metrics__title">图表指标</span>
            <span className="stock-metrics__hint">
              点击指标展示，再次点击隐藏 · 已选 {selectedCount}
            </span>
          </div>
          <div className="stock-metrics__groups">
            {STOCK_CHART_GROUPS.map((group) => {
              const metrics = getGroupMetrics(group.key)
              const activeKeys = selected[group.key]
              return (
                <div className="stock-metrics__group" key={group.key}>
                  <div className="stock-metrics__group-head">
                    <span className={`stock-metrics__group-tag stock-metrics__group-tag--${group.key}`}>
                      {group.label}
                    </span>
                    <span className="stock-metrics__group-desc">
                      {group.description} · 已选 {activeKeys.length}/{metrics.length}
                    </span>
                    {group.key === 'quarterly' ? (
                      <Tooltip title="打开使用合并报表（report_type=1），关闭使用单季合并（report_type=2）；仅影响利润表、现金流量表，资产负债表为时点余额不区分口径">
                        <label className="stock-metrics__report-switch">
                          <span className="stock-metrics__report-switch-label">报表类型</span>
                          <Switch
                            size="small"
                            checked={reportType === '1'}
                            onChange={(checked) => setReportType(checked ? '1' : '2')}
                            checkedChildren="合并报表"
                            unCheckedChildren="单季合并"
                            aria-label="三大报表报告类型"
                          />
                        </label>
                      </Tooltip>
                    ) : null}
                  </div>
                  <div className="stock-metrics__list">
                    {metrics.map((metric) => {
                      const active = activeKeys.includes(metric.key)
                      return (
                        <button
                          key={metric.key}
                          type="button"
                          className={`stock-metric-chip${active ? ' stock-metric-chip--active' : ''}`}
                          style={{ '--metric-color': metric.color } as CSSProperties}
                          aria-pressed={active}
                          title={metric.description}
                          onClick={() => toggleMetric(group.key, metric.key)}
                        >
                          <span className="stock-metric-chip__dot" />
                          <span className="stock-metric-chip__table">{metric.tableLabel}</span>
                          <span className="stock-metric-chip__label">{metric.label}</span>
                        </button>
                      )
                    })}
                  </div>
                </div>
              )
            })}
          </div>
          <div className="stock-metrics__tip">
            日线指标在最上方，季度指标居中（按报告期分季度刻度），分红送股在最下方（按事件日独立成图） · 三张图各自独立时间轴与缩放 · 利润表 / 现金流量表口径由季度指标组「报表类型」开关切换（资产负债表不区分）
          </div>
        </Card>

        {/* 左下：预留区域 */}
        <Card className="stock-detail-card stock-blank-card" variant="borderless">
          <div className="stock-blank">
            <span className="stock-blank__text">预留区域</span>
          </div>
        </Card>

        {/* 右下：ECharts 图表 */}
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
                    <div className="stock-chart__pane-title">日线指标 · 交易日</div>
                    <div className="stock-chart__pane-chart">
                      <EChart
                        option={chartOptions.daily}
                        loading={loading}
                        ariaLabel={`${basic.name} 日线指标走势图`}
                      />
                    </div>
                  </div>
                ) : null}
                {chartOptions.quarterly ? (
                  <div className="stock-chart__pane stock-chart__pane--quarterly">
                    <div className="stock-chart__pane-title">
                      季度指标 · 报告期（横轴按季度）
                    </div>
                    <div className="stock-chart__pane-chart">
                      <EChart
                        option={chartOptions.quarterly}
                        loading={loading}
                        ariaLabel={`${basic.name} 季度指标走势图`}
                      />
                    </div>
                  </div>
                ) : null}
                {chartOptions.dividend ? (
                  <div className="stock-chart__pane stock-chart__pane--dividend">
                    <div className="stock-chart__pane-title">分红送股 · 除权除息日</div>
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
