import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { App, Button, Card, Empty, Table, Tag, Tooltip, Typography, type TableProps } from 'antd'
import SearchWidget, {
  type SearchFieldConfig,
  type SearchValues,
} from '../../components/search-widget'
import { fetchStockList, type StockBasicItem, type StockListParams } from '../../api/stock'
import { STOCK_IS_HS_META, STOCK_LIST_STATUS_META } from '../../constants/stock'
import { formatYmd } from '../../utils/stock'

/** 默认每页条数（后端默认 20，范围 1~100） */
const DEFAULT_PAGE_SIZE = 20
const PAGE_SIZE_OPTIONS = [10, 20, 50, 100]

/** 搜索项配置：股票代码、股票名称、地区、所属行业、实控人性质 */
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
]

/** 把搜索组件收集到的值转换成列表接口的查询参数 */
function buildListParams(values: SearchValues): StockListParams {
  return {
    symbol: values.symbol || undefined,
    name: values.name || undefined,
    area: values.area || undefined,
    industry: values.industry || undefined,
    actEntType: values.actEntType || undefined,
  }
}

const createColumns = (
  onViewDetail: (record: StockBasicItem) => void,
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
    title: '拼音',
    dataIndex: 'cnspell',
    width: 64,
    ellipsis: { showTitle: false },
    render: (value?: string | null) =>
      value ? (
        <Tooltip title={value}>
          <span className="stock-cnspell">{value}</span>
        </Tooltip>
      ) : (
        '-'
      ),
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
  const [stocks, setStocks] = useState<StockBasicItem[]>([])
  const [loading, setLoading] = useState(false)
  const [current, setCurrent] = useState(1)
  const [pageSize, setPageSize] = useState(DEFAULT_PAGE_SIZE)
  const [total, setTotal] = useState(0)
  // 最近一次查询条件：翻页 / 改每页条数时复用，不丢筛选
  const lastValuesRef = useRef<SearchValues>({})
  // 请求序号：后发出的请求覆盖先发出的，避免慢响应把新结果冲掉
  const requestSeq = useRef(0)

  // 打开股票详情页：标签页标题优先展示「名称(代码)」，路由缓存按完整地址区分
  const handleViewDetail = useCallback(
    (record: StockBasicItem) => {
      navigate(`/stock/detail/${encodeURIComponent(record.tsCode)}`, {
        state: { tabTitle: `${record.name}(${record.symbol})` },
      })
    },
    [navigate],
  )

  const columns = useMemo(() => createColumns(handleViewDetail), [handleViewDetail])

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

  // 首次进入页面拉取第一页
  useEffect(() => {
    void loadStocks({}, 1, DEFAULT_PAGE_SIZE)
  }, [loadStocks])

  const handlePageChange = (page: number, size: number) => {
    const nextSize = size || pageSize
    // 切换每页条数后页码从第一页重新开始
    const nextPage = nextSize !== pageSize ? 1 : page
    void loadStocks(lastValuesRef.current, nextPage, nextSize)
  }

  return (
    <div className="stock-list-page">
      <SearchWidget searchConfig={searchConfig} loading={loading} onSearch={handleSearch} />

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
          scroll={{ x: 1072 }}
          locale={{
            emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无股票数据" />,
          }}
        />
      </Card>
    </div>
  )
}
