import { useCallback, useEffect, useMemo, useRef, useState, type CSSProperties } from 'react'
import { useParams } from 'react-router-dom'
import { Button, Card, Empty, Result, Tag, Tooltip } from 'antd'
import { ReloadOutlined } from '@ant-design/icons'
import dayjs from 'dayjs'
import EChart from '../../components/echart'
import { fetchStockChart, type StockChartData } from '../../api/stock'
import {
  DEFAULT_STOCK_CHART_METRICS,
  STOCK_CHART_INDICATOR_FIELDS,
  STOCK_CHART_METRICS,
} from '../../constants/stockChart'
import { STOCK_IS_HS_META, STOCK_LIST_STATUS_META } from '../../constants/stock'
import { formatYmd } from '../../utils/stock'
import { buildStockChartOption } from './stockChartOption'

/** 详情页图表默认起始日期（结束日期取当天） */
const DEFAULT_CHART_START_DATE = '2015-01-01'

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
 *  - 右上：图表指标选择（12 个指标，单击展示、再次单击隐藏）
 *  - 左下：预留区域
 *  - 右下：ECharts 图表（默认展示收盘价 + 股息率 + 股东人数 + 分红）
 */
export default function StockDetail() {
  const { tsCode = '' } = useParams<{ tsCode: string }>()
  const [data, setData] = useState<StockChartData | null>(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [selected, setSelected] = useState<string[]>(DEFAULT_STOCK_CHART_METRICS)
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
      const result = await fetchStockChart(
        {
          tsCode: code,
          startDate: DEFAULT_CHART_START_DATE,
          endDate: dayjs().format('YYYY-MM-DD'),
          metrics: STOCK_CHART_INDICATOR_FIELDS,
        },
        controller.signal,
      )
      if (seq !== requestSeq.current) return
      setData(result)
    } catch (err) {
      if (seq !== requestSeq.current || controller.signal.aborted) return
      setError(err instanceof Error ? err.message : '查询股票图表数据失败')
    } finally {
      if (seq === requestSeq.current) setLoading(false)
    }
  }, [])

  useEffect(() => {
    // 切换股票时清空旧数据并重置指标选择，避免短暂展示上一只股票的信息
    setData(null)
    setSelected(DEFAULT_STOCK_CHART_METRICS)
    void loadChart(tsCode)
    // 组件卸载（或开发环境 StrictMode 模拟卸载）时取消在途请求，避免重复请求
    return () => {
      abortRef.current?.abort()
    }
  }, [tsCode, loadChart])

  const toggleMetric = (key: string) => {
    setSelected((prev) =>
      prev.includes(key) ? prev.filter((item) => item !== key) : [...prev, key],
    )
  }

  const chartOption = useMemo(
    () => (data ? buildStockChartOption(data, selected) : null),
    [data, selected],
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
  const emptyText = !hasPrice
    ? '暂无行情数据'
    : selected.length === 0
      ? '请选择要展示的指标'
      : '所选指标暂无数据'
  const emptyDescription = !hasPrice
    ? '该股票暂无每日指标数据，请先同步每日指标、股东户数、分红送股等数据'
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
              点击指标展示，再次点击隐藏 · 已选 {selected.length}/{STOCK_CHART_METRICS.length}
            </span>
          </div>
          <div className="stock-metrics__list">
            {STOCK_CHART_METRICS.map((metric) => {
              const active = selected.includes(metric.key)
              return (
                <button
                  key={metric.key}
                  type="button"
                  className={`stock-metric-chip${active ? ' stock-metric-chip--active' : ''}`}
                  style={{ '--metric-color': metric.color } as CSSProperties}
                  aria-pressed={active}
                  title={metric.description}
                  onClick={() => toggleMetric(metric.key)}
                >
                  <span className="stock-metric-chip__dot" />
                  <span>{metric.label}</span>
                </button>
              )
            })}
          </div>
          <div className="stock-metrics__tip">
            不同单位的指标自动分配左右坐标轴，鼠标悬浮可查看具体数值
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
              共 {data.priceSeries.length} 个交易日 · 指标按报告期末落位
            </span>
          </div>
          <div className="stock-chart__body">
            {chartOption ? (
              <EChart option={chartOption} loading={loading} ariaLabel={`${basic.name} 行情走势图`} />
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
