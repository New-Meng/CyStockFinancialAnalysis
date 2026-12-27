import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import {
  App,
  Breadcrumb,
  Button,
  Card,
  Empty,
  Table,
  Tag,
  Tooltip,
  type TableProps,
} from 'antd'
import { ArrowLeftOutlined } from '@ant-design/icons'
import SearchWidget, {
  type SearchFieldConfig,
  type SearchValues,
  type SearchWidgetActions,
} from '../../components/search-widget'
import {
  fetchIndustryClassify,
  fetchIndustryClassifyPath,
  type IndustryClassifyItem,
  type IndustryClassifyListParams,
} from '../../api/industry'
import {
  INDUSTRY_IS_PUB_META,
  INDUSTRY_LEVEL_META,
  INDUSTRY_LEVEL_OPTIONS,
} from '../../constants/industry'

/** 默认每页条数 */
const DEFAULT_PAGE_SIZE = 10
const PAGE_SIZE_OPTIONS = [10, 20, 50, 100]

/** 默认查询条件：进入页面先展示所有一级行业 */
const DEFAULT_SEARCH_VALUES: SearchValues = { level: 'L1' }

/** 全部搜索字段的空值（从地址栏带参数进入时先清空旧条件，避免残留 parentCode / name 挡住结果） */
const EMPTY_SEARCH_VALUES: SearchValues = {
  name: undefined,
  level: undefined,
  indexCode: undefined,
  parentCode: undefined,
}

/**
 * 从地址栏读取行业定位参数（股票列表点击某个申万行业跳转带入）：
 * level（L1 / L2 / L3）+ indexCode（该行业指数代码，如 801010.SI）。
 * 非法 level 忽略；两者都为空返回 null（按默认查一级行业）。
 */
function parseClassifyFilter(search: string): SearchValues | null {
  const sp = new URLSearchParams(search)
  const rawLevel = sp.get('level')?.trim().toUpperCase()
  const level = rawLevel && INDUSTRY_LEVEL_META[rawLevel] ? rawLevel : undefined
  const indexCode = sp.get('indexCode')?.trim() || undefined
  if (!level && !indexCode) return null
  return { level, indexCode }
}

/**
 * 下钻路径节点：记录「当前正在看哪一层列表」对应的搜索条件
 * - level / parentCode / name 用于点击路径回退时回填搜索表单并重新查询
 * - label 仅用于面包屑展示
 */
interface DrillNode {
  key: string
  label: string
  level?: string
  parentCode?: string
  name?: string
  /** 行业指数代码（精确过滤用；仅地址栏带参进入的节点可能有，普通下钻不设置） */
  indexCode?: string
}

/** 根节点：默认全部一级行业 */
const ROOT_CRUMB: DrillNode = { key: 'root', label: '一级行业', level: 'L1' }

/** 手动查询（非下钻）时，按当前生效条件生成一个路径节点 */
function describeSearchNode(
  level?: string,
  parentCode?: string,
  name?: string,
  indexCode?: string,
): string {
  if (name) return `“${name}”`
  if (indexCode) return indexCode
  if (parentCode) return parentCode
  const meta = level ? INDUSTRY_LEVEL_META[level] : undefined
  return meta ? meta.label : '全部分类'
}

/** 搜索项配置：行业名称、分类等级、父级行业代码 */
const searchConfig: SearchFieldConfig[] = [
  {
    name: 'name',
    label: '行业名称',
    type: 'input',
    placeholder: '请输入行业名称（包含匹配）',
    componentProps: { maxLength: 32 },
  },
  {
    name: 'level',
    label: '分类等级',
    type: 'select',
    options: INDUSTRY_LEVEL_OPTIONS,
    placeholder: '请选择分类等级',
    transform: (value) => (typeof value === 'string' ? value.toUpperCase() : value),
  },
  {
    name: 'indexCode',
    label: '指数代码',
    type: 'input',
    placeholder: '如 801010.SI（精确匹配）',
    componentProps: { maxLength: 16 },
  },
  {
    name: 'parentCode',
    label: '父级行业代码',
    type: 'input',
    placeholder: '如 801010.SI',
    componentProps: { maxLength: 16 },
  },
]

/**
 * 按接口返回的「根 → 目标节点」完整路径构建面包屑栈：
 * - 根节点固定为「一级行业」
 * - 祖先节点按「查看其下级」的视图压栈（如一级行业节点 → level=L2 + parentCode=该节点）
 * - 目标节点自身作为末层，用 level + indexCode 精确展示该节点
 */
function buildLocatedDrillStack(chain: IndustryClassifyItem[], fallbackLevel?: string): DrillNode[] {
  const stack: DrillNode[] = [ROOT_CRUMB]
  chain.slice(0, -1).forEach((ancestor) => {
    const ancestorLevel = ancestor.level.toUpperCase()
    const nextLevel = ancestorLevel === 'L1' ? 'L2' : ancestorLevel === 'L2' ? 'L3' : null
    if (!nextLevel) return
    stack.push({
      key: `${ancestor.indexCode}-${nextLevel}`,
      label: `${ancestor.industryName}（${ancestor.indexCode}）`,
      level: nextLevel,
      parentCode: ancestor.indexCode,
    })
  })
  const target = chain[chain.length - 1]
  const targetLevel = (target.level || fallbackLevel || '').toUpperCase() || undefined
  stack.push({
    key: `locate-${target.indexCode}`,
    label: `${target.industryName}（${target.indexCode}）`,
    level: targetLevel,
    indexCode: target.indexCode,
  })
  return stack
}

/** 把搜索组件收集到的值转换成列表接口的查询参数 */
function buildListParams(values: SearchValues): IndustryClassifyListParams {
  return {
    name: values.name || undefined,
    level: values.level || undefined,
    indexCode: values.indexCode || undefined,
    parentCode: values.parentCode || undefined,
  }
}

const createColumns = (
  onDrillDown: (record: IndustryClassifyItem, nextLevel: 'L2' | 'L3') => void,
  onViewDetail: (record: IndustryClassifyItem) => void,
): NonNullable<TableProps<IndustryClassifyItem>['columns']> => [
  {
    title: '指数代码',
    dataIndex: 'indexCode',
    width: 112,
    render: (value: string) => <span className="industry-index-code">{value}</span>,
  },
  {
    title: '行业名称',
    dataIndex: 'industryName',
    width: 160,
    ellipsis: { showTitle: false },
    render: (value: string) => (
      <Tooltip title={value} placement="topLeft">
        <span className="industry-name">{value}</span>
      </Tooltip>
    ),
  },
  {
    title: '分类等级',
    dataIndex: 'level',
    width: 96,
    render: (value?: string | null) => {
      if (!value) return '-'
      const meta = INDUSTRY_LEVEL_META[value.toUpperCase()]
      return (
        <Tag color={meta?.color ?? 'default'} style={{ marginInlineEnd: 0 }}>
          {meta?.label ?? value}
        </Tag>
      )
    },
  },
  {
    title: '行业代码',
    dataIndex: 'industryCode',
    width: 100,
    render: (value?: string | null) =>
      value ? <span className="industry-index-code">{value}</span> : '-',
  },
  {
    title: '父级行业代码',
    dataIndex: 'parentCode',
    width: 124,
    ellipsis: { showTitle: false },
    render: (value?: string | null) =>
      value ? (
        <Tooltip title={value}>
          <span className="industry-index-code">{value}</span>
        </Tooltip>
      ) : (
        '-'
      ),
  },
  {
    title: '是否发布',
    dataIndex: 'isPub',
    width: 84,
    render: (value?: string | null) => {
      if (!value) return '-'
      const meta = INDUSTRY_IS_PUB_META[value.toUpperCase()]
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
    title: '操作',
    key: 'action',
    width: 100,
    fixed: 'right',
    render: (_, record) => {
      const level = (record.level || '').toUpperCase()
      if (level === 'L1') {
        return (
          <Button type="link" size="small" onClick={() => onDrillDown(record, 'L2')}>
            查看二级
          </Button>
        )
      }
      if (level === 'L2') {
        return (
          <Button type="link" size="small" onClick={() => onDrillDown(record, 'L3')}>
            查看三级
          </Button>
        )
      }
      if (level === 'L3') {
        return (
          <Button type="link" size="small" onClick={() => onViewDetail(record)}>
            查看明细
          </Button>
        )
      }
      return '-'
    },
  },
]

export default function IndustryClassifyList() {
  const { message } = App.useApp()
  const navigate = useNavigate()
  const location = useLocation()
  const searchRef = useRef<SearchWidgetActions>(null)
  // 地址栏带入的行业定位参数（股票列表点击申万行业跳转时带 level + indexCode）
  const urlFilter = useMemo(() => parseClassifyFilter(location.search), [location.search])
  const [items, setItems] = useState<IndustryClassifyItem[]>([])
  const [loading, setLoading] = useState(false)
  const [current, setCurrent] = useState(1)
  const [pageSize, setPageSize] = useState(DEFAULT_PAGE_SIZE)
  const [total, setTotal] = useState(0)
  // 从地址栏定位行业（先查路径接口拿祖先链）时的加载态
  const [locating, setLocating] = useState(false)
  // 下钻路径：从「一级行业」根节点起，每次下钻追加一层，用于面包屑回退
  const [drillStack, setDrillStack] = useState<DrillNode[]>([ROOT_CRUMB])
  const drillStackRef = useRef<DrillNode[]>([ROOT_CRUMB])
  // 最近一次查询条件：翻页 / 改每页条数时复用，不丢筛选
  const lastValuesRef = useRef<SearchValues>(DEFAULT_SEARCH_VALUES)
  // 消费完地址栏参数后会清理地址栏，用该标记忽略清理引起的空参数变更
  const ignoreEmptySearchRef = useRef(false)
  // 请求序号：后发出的请求覆盖先发出的，避免慢响应把新结果冲掉
  const requestSeq = useRef(0)

  /** 更新下钻路径（同步 ref，避免异步回调里读到旧值） */
  const applyDrillStack = useCallback((nextStack: DrillNode[]) => {
    drillStackRef.current = nextStack
    setDrillStack(nextStack)
  }, [])

  /** 跳到栈中某一层：截断路径、回填搜索表单并触发查询 */
  const handleJumpToDepth = useCallback(
    (depth: number) => {
      const stack = drillStackRef.current
      const node = stack[depth]
      if (!node) return
      applyDrillStack(stack.slice(0, depth + 1))
      const actions = searchRef.current
      if (!actions) return
      // 清空行业名称，避免旧筛选条件挡住所选行业的子级列表
      actions.form.setFieldsValue({
        name: node.name,
        level: node.level,
        indexCode: node.indexCode,
        parentCode: node.parentCode,
      })
      actions.search()
    },
    [applyDrillStack],
  )

  /** 点击行操作：给搜索组件赋值下级等级与当前行业代码后自动触发查询，并把该层压入下钻路径 */
  const handleDrillDown = useCallback(
    (record: IndustryClassifyItem, nextLevel: 'L2' | 'L3') => {
      if (!searchRef.current) return
      const node: DrillNode = {
        key: `${record.indexCode}-${nextLevel}`,
        label: `${record.industryName}（${record.indexCode}）`,
        level: nextLevel,
        parentCode: record.indexCode,
      }
      applyDrillStack([...drillStackRef.current, node])
      const actions = searchRef.current
      actions.form.setFieldsValue({
        name: undefined,
        level: nextLevel,
        indexCode: undefined,
        parentCode: record.indexCode,
      })
      actions.search()
    },
    [applyDrillStack],
  )

  /**
   * 按当前查询条件校准下钻路径：
   * - 条件与路径末层一致（下钻 / 点面包屑触发）→ 保持不动
   * - 条件命中路径中某一层（如手动把等级改回上级）→ 截断到该层
   * - 其余手动查询 / 重置 → 重建为「根 + 当前条件」节点
   */
  const reconcileDrillStack = useCallback(
    (values: SearchValues) => {
      const level =
        typeof values.level === 'string' && values.level ? values.level.toUpperCase() : undefined
      const parentCode =
        typeof values.parentCode === 'string' && values.parentCode ? values.parentCode : undefined
      const name = typeof values.name === 'string' && values.name ? values.name : undefined
      const indexCode =
        typeof values.indexCode === 'string' && values.indexCode
          ? values.indexCode.toUpperCase()
          : undefined
      const sameAs = (node: DrillNode) =>
        (node.level ?? undefined) === level &&
        (node.parentCode ?? undefined) === parentCode &&
        (node.name ?? undefined) === name &&
        (node.indexCode ?? undefined) === indexCode
      const stack = drillStackRef.current
      if (sameAs(stack[stack.length - 1])) return

      const found = stack.findIndex(sameAs)
      if (found >= 0) {
        applyDrillStack(stack.slice(0, found + 1))
        return
      }
      applyDrillStack([
        ROOT_CRUMB,
        {
          key: `search-${level ?? 'all'}-${parentCode ?? ''}-${name ?? ''}-${indexCode ?? ''}`,
          label: describeSearchNode(level, parentCode, name, indexCode),
          level,
          parentCode,
          name,
          indexCode,
        },
      ])
    },
    [applyDrillStack],
  )

  /** 三级行业查看明细：跳转股票列表，带上编制行业类型 SW + 分类等级 + 行业代码作为筛选条件 */
  const handleViewDetail = useCallback(
    (record: IndustryClassifyItem) => {
      const params = new URLSearchParams({
        industryType: 'SW',
        industryLevel: (record.level || 'L3').toUpperCase(),
        industryCode: record.indexCode,
      })
      navigate(`/stock/list?${params.toString()}`)
    },
    [navigate],
  )

  const columns = useMemo(
    () => createColumns(handleDrillDown, handleViewDetail),
    [handleDrillDown, handleViewDetail],
  )

  const loadList = useCallback(
    async (values: SearchValues, page: number, size: number) => {
      const seq = ++requestSeq.current
      lastValuesRef.current = values
      setLoading(true)
      try {
        const data = await fetchIndustryClassify({ ...buildListParams(values), page, size })
        if (seq !== requestSeq.current) return
        setItems(data?.items ?? [])
        setTotal(data?.total ?? 0)
        setCurrent(data?.page ?? page)
        setPageSize(data?.size ?? size)
      } catch (error) {
        if (seq !== requestSeq.current) return
        message.error(error instanceof Error ? error.message : '查询申万行业分类失败')
      } finally {
        if (seq === requestSeq.current) setLoading(false)
      }
    },
    [message],
  )

  // 新条件查询 / 重置都回到第一页
  const handleSearch = useCallback(
    (values: SearchValues) => {
      reconcileDrillStack(values)
      void loadList(values, 1, pageSize)
    },
    [loadList, pageSize, reconcileDrillStack],
  )

  // 进入页面 / 地址栏参数变化时初始化：
  // - 带 indexCode（股票列表点击申万行业跳转入口）：调路径接口拿「根 → 目标节点」完整路径重建面包屑
  //   （上级历史不再依赖本页下钻栈），再按 level + indexCode 定位展示该节点
  // - 只带 level：清空旧条件后按该等级查询
  // - 无参数：默认展示全部一级行业
  useEffect(() => {
    const search = location.search
    if (!search && ignoreEmptySearchRef.current) {
      ignoreEmptySearchRef.current = false
      return
    }

    let cancelled = false
    const landing = async () => {
      try {
        if (urlFilter?.indexCode) {
          setLocating(true)
          try {
            const chain = await fetchIndustryClassifyPath(urlFilter.indexCode)
            if (cancelled) return
            if (chain.length) {
              const stack = buildLocatedDrillStack(chain, urlFilter.level)
              const target = stack[stack.length - 1]
              const values: SearchValues = {
                name: undefined,
                parentCode: undefined,
                level: target.level,
                indexCode: target.indexCode,
              }
              applyDrillStack(stack)
              searchRef.current?.form.setFieldsValue({ ...EMPTY_SEARCH_VALUES, ...values })
              await loadList(values, 1, DEFAULT_PAGE_SIZE)
              return
            }
            message.warning(`未找到指数代码为 ${urlFilter.indexCode} 的申万行业，已显示全部一级行业`)
          } catch (error) {
            if (cancelled) return
            message.error(
              error instanceof Error ? error.message : '查询申万行业路径失败，已显示全部一级行业',
            )
          } finally {
            if (!cancelled) setLocating(false)
          }
          if (cancelled) return
          // 节点不存在 / 路径查询失败：回落默认一级行业
          applyDrillStack([ROOT_CRUMB])
          searchRef.current?.form.setFieldsValue({ ...EMPTY_SEARCH_VALUES, ...DEFAULT_SEARCH_VALUES })
          await loadList(DEFAULT_SEARCH_VALUES, 1, DEFAULT_PAGE_SIZE)
          return
        }
        if (urlFilter) {
          applyDrillStack([ROOT_CRUMB])
          searchRef.current?.form.setFieldsValue({ ...EMPTY_SEARCH_VALUES, ...urlFilter })
          reconcileDrillStack(urlFilter)
          await loadList(urlFilter, 1, DEFAULT_PAGE_SIZE)
          return
        }
        applyDrillStack([ROOT_CRUMB])
        searchRef.current?.form.setFieldsValue({ ...EMPTY_SEARCH_VALUES, ...DEFAULT_SEARCH_VALUES })
        await loadList(DEFAULT_SEARCH_VALUES, 1, DEFAULT_PAGE_SIZE)
      } finally {
        if (!cancelled && location.search) {
          // 消费完地址栏参数即清理，避免刷新 / 再次从同一入口跳转时残留旧参数（replace 不新增历史）
          ignoreEmptySearchRef.current = true
          navigate(location.pathname, { replace: true, state: location.state })
        }
      }
    }
    void landing()
    return () => {
      cancelled = true
    }
    // 仅在地址栏参数变化时重新执行；其余依赖（message / navigate / loadList 等）均为稳定引用
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [location.search])

  const handlePageChange = (page: number, size: number) => {
    const nextSize = size || pageSize
    // 切换每页条数后页码从第一页重新开始
    const nextPage = nextSize !== pageSize ? 1 : page
    void loadList(lastValuesRef.current, nextPage, nextSize)
  }

  // 面包屑路径：末层为当前视图，其余层可点击回退
  const crumbItems = useMemo(
    () =>
      drillStack.map((node, index) => {
        const isCurrent = index === drillStack.length - 1
        return {
          title: isCurrent ? (
            <span className="industry-crumb__current">{node.label}</span>
          ) : (
            <a
              href="#"
              className="industry-crumb__link"
              onClick={(event) => {
                event.preventDefault()
                handleJumpToDepth(index)
              }}
            >
              {node.label}
            </a>
          ),
        }
      }),
    [drillStack, handleJumpToDepth],
  )

  return (
    <div className="industry-list-page">
      <SearchWidget
        ref={searchRef}
        searchConfig={searchConfig}
        initialValues={DEFAULT_SEARCH_VALUES}
        loading={loading || locating}
        onSearch={handleSearch}
      />

      <Card className="page-card">
        <div className="industry-crumb-bar">
          <Breadcrumb className="industry-crumb" items={crumbItems} />
          {drillStack.length > 1 ? (
            <Button
              type="link"
              size="small"
              className="industry-crumb__back"
              icon={<ArrowLeftOutlined />}
              onClick={() => handleJumpToDepth(drillStack.length - 2)}
            >
              返回上一级
            </Button>
          ) : null}
        </div>
        <Table<IndustryClassifyItem>
          rowKey="indexCode"
          size="middle"
          loading={loading || locating}
          columns={columns}
          dataSource={items}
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
          scroll={{ x: 876 }}
          locale={{
            emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无行业分类数据" />,
          }}
        />
      </Card>
    </div>
  )
}
