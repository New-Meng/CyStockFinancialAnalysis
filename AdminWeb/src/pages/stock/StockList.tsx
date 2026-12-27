import { Fragment, useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import { App, Button, Card, Empty, Table, Tag, Tooltip, Typography, type TableProps } from 'antd'
import SearchWidget, {
  type SearchFieldConfig,
  type SearchValues,
  type SearchWidgetActions,
} from '../../components/search-widget'
import { fetchStockList, type StockBasicItem, type StockListParams } from '../../api/stock'
import {
  INDUSTRY_LEVEL_META,
  INDUSTRY_LEVEL_OPTIONS,
  INDUSTRY_TYPE_OPTIONS,
} from '../../constants/industry'
import { STOCK_IS_HS_META, STOCK_LIST_STATUS_META } from '../../constants/stock'
import { formatYmd } from '../../utils/stock'

/** 默认每页条数（后端默认 20，范围 1~100） */
const DEFAULT_PAGE_SIZE = 20
const PAGE_SIZE_OPTIONS = [10, 20, 50, 100]

/** 搜索项配置：股票代码、股票名称、地区、所属行业、实控人性质、行业分类过滤（编制类型 / 等级 / 代码） */
const searchConfig: SearchFieldConfig[] = [
  {
    name: 'symbol',
    label: '股票代码',
    type: 'input',
    placeholder: '如 600519（精确匹配）',
    componentProps: { maxLength: 16 },
  },
  {
    name: 'name',
    label: '股票名称',
    type: 'input',
    placeholder: '请输入股票名称',
    componentProps: { maxLength: 32 },
  },
  {
    name: 'area',
    label: '地区',
    type: 'input',
    placeholder: '如 贵州',
    componentProps: { maxLength: 32 },
  },
  {
    name: 'industry',
    label: '所属行业',
    type: 'input',
    placeholder: '如 白酒',
    componentProps: { maxLength: 32 },
  },
  {
    name: 'actEntType',
    label: '实控人性质',
    type: 'input',
    placeholder: '如 地方国企',
    componentProps: { maxLength: 32 },
  },
  {
    name: 'industryType',
    label: '编制行业类型',
    type: 'select',
    options: INDUSTRY_TYPE_OPTIONS,
    placeholder: '如 申万',
    transform: (value) => (typeof value === 'string' ? value.toUpperCase() : value),
  },
  {
    name: 'industryLevel',
    label: '行业分类等级',
    type: 'select',
    options: INDUSTRY_LEVEL_OPTIONS,
    placeholder: '如 三级行业',
    transform: (value) => (typeof value === 'string' ? value.toUpperCase() : value),
  },
  {
    name: 'industryCode',
    label: '行业分类代码',
    type: 'input',
    placeholder: '如 850111.SI',
    componentProps: { maxLength: 16 },
  },
]

/** 全部搜索字段的空值（从行业分类页带条件跳转时，先清掉旧条件再写入行业筛选） */
const EMPTY_SEARCH_VALUES: SearchValues = {
  symbol: undefined,
  name: undefined,
  area: undefined,
  industry: undefined,
  actEntType: undefined,
  industryType: undefined,
  industryLevel: undefined,
  industryCode: undefined,
}

/** 把搜索组件收集到的值转换成列表接口的查询参数 */
function buildListParams(values: SearchValues): StockListParams {
  return {
    symbol: values.symbol || undefined,
    name: values.name || undefined,
    area: values.area || undefined,
    industry: values.industry || undefined,
    actEntType: values.actEntType || undefined,
    industryType: values.industryType || undefined,
    industryLevel: values.industryLevel || undefined,
    industryCode: values.industryCode || undefined,
  }
}

/**
 * 从地址栏读取行业分类跳转参数（申万行业分类页「查看明细」带入）：
 * industryType / industryLevel / industryCode。没传 industryType 时视为没有行业筛选（等级/代码也忽略，与后端同口径）。
 */
function parseIndustryFilter(search: string): SearchValues | null {
  const sp = new URLSearchParams(search)
  const industryType = sp.get('industryType')?.trim().toUpperCase()
  if (!industryType) return null
  const industryLevel = sp.get('industryLevel')?.trim().toUpperCase() || undefined
  const industryCode = sp.get('industryCode')?.trim() || undefined
  return { industryType, industryLevel, industryCode }
}

type IndustryLevel = 'L1' | 'L2' | 'L3'

/** 申万行业链中的一段（只保留代码与名称都有的级别） */
interface SwIndustryLink {
  level: IndustryLevel
  code: string
  name: string
}

/** 从股票行数据提取申万一/二/三级行业（无归属或该级为空则跳过，保持一→二→三顺序） */
function resolveSwIndustryChain(record: StockBasicItem): SwIndustryLink[] {
  const levels: Array<{ level: IndustryLevel; code?: string | null; name?: string | null }> = [
    { level: 'L1', code: record.swL1Code, name: record.swL1Name },
    { level: 'L2', code: record.swL2Code, name: record.swL2Name },
    { level: 'L3', code: record.swL3Code, name: record.swL3Name },
  ]
  const chain: SwIndustryLink[] = []
  levels.forEach((it) => {
    if (it.code && it.name) chain.push({ level: it.level, code: it.code, name: it.name })
  })
  return chain
}

const createColumns = (
  onViewDetail: (record: StockBasicItem) => void,
  onViewIndustry: (level: IndustryLevel, code: string) => void,
): NonNullable<TableProps<StockBasicItem>['columns']> => [
  {
    title: '股票代码',
    dataIndex: 'symbol',
    width: 84,
    render: (value: string) => <span className="stock-code">{value}</span>,
  },
  {
    title: '股票名称',
    dataIndex: 'name',
    width: 100,
    ellipsis: { showTitle: false },
    render: (value: string, record) => {
      const tip = record.fullname && record.fullname !== value ? `${value}（${record.fullname}）` : value
      return (
        <Tooltip title={tip} placement="topLeft">
          <span className="stock-name">{value}</span>
        </Tooltip>
      )
    },
  },
  {
    title: 'TS代码',
    dataIndex: 'tsCode',
    width: 96,
    render: (value: string) => <span className="stock-ts-code">{value}</span>,
  },
  {
    title: '申万行业',
    key: 'swIndustry',
    width: 240,
    ellipsis: { showTitle: false },
    render: (_, record) => {
      const chain = resolveSwIndustryChain(record)
      if (!chain.length) return '-'
      const tip = chain
        .map((it) => `${INDUSTRY_LEVEL_META[it.level].label}：${it.name}（${it.code}）`)
        .join('\n')
      return (
        <Tooltip title={<span style={{ whiteSpace: 'pre-line' }}>{tip}</span>} placement="topLeft">
          <span className="stock-sw-industry">
            {chain.map((it, index) => (
              <Fragment key={it.level}>
                {index > 0 ? <span className="stock-sw-sep"> / </span> : null}
                <Typography.Link
                  className="stock-sw-link"
                  onClick={() => onViewIndustry(it.level, it.code)}
                >
                  {it.name}
                </Typography.Link>
              </Fragment>
            ))}
          </span>
        </Tooltip>
      )
    },
  },
  {
    title: '地区',
    dataIndex: 'area',
    width: 60,
    ellipsis: { showTitle: false },
    render: (value?: string | null) =>
      value ? (
        <Tooltip title={value}>
          <span>{value}</span>
        </Tooltip>
      ) : (
        '-'
      ),
  },
  {
    title: '行业',
    dataIndex: 'industry',
    width: 84,
    ellipsis: { showTitle: false },
    render: (value?: string | null) =>
      value ? (
        <Tooltip title={value} placement="topLeft">
          <span>{value}</span>
        </Tooltip>
      ) : (
        '-'
      ),
  },
  {
    title: '市场',
    dataIndex: 'market',
    width: 62,
    render: (value?: string | null) => value ?? '-',
  },
  {
    title: '上市状态',
    dataIndex: 'listStatus',
    width: 76,
    render: (value?: string | null) => {
      if (!value) return '-'
      const meta = STOCK_LIST_STATUS_META[value]
      return (
        <Tag color={meta?.color ?? 'default'} style={{ marginInlineEnd: 0 }}>
          {meta?.label ?? value}
        </Tag>
      )
    },
  },
  {
    title: '沪深港通',
    dataIndex: 'isHs',
    width: 76,
    render: (value?: string | null) => {
      if (!value) return '-'
      const meta = STOCK_IS_HS_META[value]
      return meta ? (
        <Tag color={meta.color} style={{ marginInlineEnd: 0 }}>
          {meta.label}
        </Tag>
      ) : (
        value
      )
    },
  },
  {
    title: '上市日期',
    dataIndex: 'listDate',
    width: 92,
    render: (value: string | null | undefined, record) => {
      const text = formatYmd(value)
      if (!record.delistDate) return <span className="stock-date">{text}</span>
      return (
        <Tooltip title={`退市日期：${formatYmd(record.delistDate)}`}>
          <span className="stock-date">{text}</span>
        </Tooltip>
      )
    },
  },
  {
    title: '实控人',
    dataIndex: 'actName',
    width: 120,
    ellipsis: { showTitle: false },
    render: (value?: string | null) =>
      value ? (
        <Tooltip title={value} placement="topLeft">
          <span>{value}</span>
        </Tooltip>
      ) : (
        '-'
      ),
  },
  {
    title: '实控人性质',
    dataIndex: 'actEntType',
    width: 88,
    ellipsis: { showTitle: false },
    render: (value?: string | null) =>
      value ? (
        <Tooltip title={value} placement="topLeft">
          <span>{value}</span>
        </Tooltip>
      ) : (
        '-'
      ),
  },
  {
    title: '操作',
    key: 'action',
    width: 68,
    fixed: 'right',
    render: (_, record) => (
      <Button
        type="link"
        size="small"
        className="stock-action-btn"
        onClick={() => onViewDetail(record)}
      >
        详情
      </Button>
    ),
  },
]

export default function StockList() {
  const { message } = App.useApp()
  const navigate = useNavigate()
  const location = useLocation()
  const searchRef = useRef<SearchWidgetActions>(null)
  const [stocks, setStocks] = useState<StockBasicItem[]>([])
  const [loading, setLoading] = useState(false)
  const [current, setCurrent] = useState(1)
  const [pageSize, setPageSize] = useState(DEFAULT_PAGE_SIZE)
  const [total, setTotal] = useState(0)
  // 最近一次查询条件：翻页 / 改每页条数时复用，不丢筛选
  const lastValuesRef = useRef<SearchValues>({})
  // 请求序号：后发出的请求覆盖先发出的，避免慢响应把新结果冲掉
  const requestSeq = useRef(0)
  // 地址栏带入的行业分类筛选（申万行业分类页「查看明细」跳转时带 industryType/industryLevel/industryCode）
  const industryFilter = useMemo(() => parseIndustryFilter(location.search), [location.search])

  // 打开股票详情页：标签页标题优先展示「名称(代码)」，路由缓存按完整地址区分
  const handleViewDetail = useCallback(
    (record: StockBasicItem) => {
      navigate(`/stock/detail/${encodeURIComponent(record.tsCode)}`, {
        state: { tabTitle: `${record.name}(${record.symbol})` },
      })
    },
    [navigate],
  )

  // 点击申万一级/二级/三级行业：带行业级别 + 指数代码跳转行业分类页，由该页读取参数回填条件并查询
  const handleViewIndustry = useCallback(
    (level: IndustryLevel, code: string) => {
      const params = new URLSearchParams({ level, indexCode: code })
      navigate(`/industry/classify?${params.toString()}`)
    },
    [navigate],
  )

  const columns = useMemo(
    () => createColumns(handleViewDetail, handleViewIndustry),
    [handleViewDetail, handleViewIndustry],
  )

  const loadStocks = useCallback(
    async (values: SearchValues, page: number, size: number) => {
      const seq = ++requestSeq.current
      lastValuesRef.current = values
      setLoading(true)
      try {
        const data = await fetchStockList({ ...buildListParams(values), page, size })
        if (seq !== requestSeq.current) return
        setStocks(data?.items ?? [])
        setTotal(data?.total ?? 0)
        setCurrent(data?.page ?? page)
        setPageSize(data?.size ?? size)
      } catch (error) {
        if (seq !== requestSeq.current) return
        message.error(error instanceof Error ? error.message : '查询股票列表失败')
      } finally {
        if (seq === requestSeq.current) setLoading(false)
      }
    },
    [message],
  )

  // 新条件查询 / 重置都回到第一页
  const handleSearch = useCallback(
    (values: SearchValues) => {
      void loadStocks(values, 1, pageSize)
    },
    [loadStocks, pageSize],
  )

  // 首次进入页面拉取第一页；从行业分类页跳转带条件时，把条件回填到搜索表单并按其查询（其余旧条件清掉）
  useEffect(() => {
    if (industryFilter) {
      searchRef.current?.form.setFieldsValue({ ...EMPTY_SEARCH_VALUES, ...industryFilter })
      void loadStocks(industryFilter, 1, DEFAULT_PAGE_SIZE)
      return
    }
    void loadStocks({}, 1, DEFAULT_PAGE_SIZE)
  }, [industryFilter, loadStocks])

  const handlePageChange = (page: number, size: number) => {
    const nextSize = size || pageSize
    // 切换每页条数后页码从第一页重新开始
    const nextPage = nextSize !== pageSize ? 1 : page
    void loadStocks(lastValuesRef.current, nextPage, nextSize)
  }

  return (
    <div className="stock-list-page">
      <SearchWidget
        ref={searchRef}
        searchConfig={searchConfig}
        loading={loading}
        onSearch={handleSearch}
      />

      <Card
        className="page-card"
        title="股票列表"
        extra={<Typography.Text type="secondary">共 {total} 条</Typography.Text>}
      >
        <Table<StockBasicItem>
          rowKey="tsCode"
          size="middle"
          loading={loading}
          columns={columns}
          dataSource={stocks}
          pagination={{
            current,
            pageSize,
            total,
            showSizeChanger: true,
            pageSizeOptions: PAGE_SIZE_OPTIONS,
            showQuickJumper: true,
            showTotal: (count) => `共 ${count} 条`,
            onChange: handlePageChange,
          }}
          scroll={{ x: 1248 }}
          locale={{
            emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无股票数据" />,
          }}
        />
      </Card>
    </div>
  )
}
