import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { App, Button, Card, Empty, Popconfirm, Progress, Table, Tag, Tooltip, Typography, type TableProps } from 'antd'
import { PlusOutlined } from '@ant-design/icons'
import type { Dayjs } from 'dayjs'
import SearchWidget, {
  type SearchFieldConfig,
  type SearchValues,
} from '../../components/search-widget'
import {
  deleteSyncTask,
  fetchSyncTaskList,
  pauseSyncTask,
  startSyncTask,
  type SyncTaskListParams,
  type SyncTaskSnapshot,
  type SyncTaskStatus,
  type SyncTaskType,
} from '../../api/syncTask'
import {
  SYNC_TASK_STATUS_META,
  SYNC_TASK_STATUS_OPTIONS,
  SYNC_TASK_TYPE_META,
  SYNC_TASK_TYPE_OPTIONS,
} from '../../constants/syncTask'
import CreateTaskModal from './CreateTaskModal'
import FailedDetailsModal from './FailedDetailsModal'

/** 默认每页条数（后端默认值同为 20，范围 1~100） */
const DEFAULT_PAGE_SIZE = 20
const PAGE_SIZE_OPTIONS = [10, 20, 50, 100]
/** 终态任务不可再开始 / 暂停，操作列显示占位 */
const TERMINAL_STATUSES: string[] = ['SUCCESS', 'PARTIAL_SUCCESS', 'FAILED', 'CANCELED']

type TaskActionType = 'start' | 'pause' | 'delete'

/** 搜索项配置：任务状态、任务类型、创建时间段 */
const searchConfig: SearchFieldConfig[] = [
  {
    name: 'status',
    label: '任务状态',
    type: 'select',
    options: SYNC_TASK_STATUS_OPTIONS,
    placeholder: '请选择任务状态',
  },
  {
    name: 'taskType',
    label: '任务类型',
    type: 'select',
    options: SYNC_TASK_TYPE_OPTIONS,
    placeholder: '请选择任务类型',
  },
  {
    name: 'createdDateRange',
    label: '创建时间',
    type: 'dateRange',
    placeholder: ['开始日期', '结束日期'],
  },
]

function formatNumber(value?: number | null): string {
  return (value ?? 0).toLocaleString('zh-CN')
}

/** 把搜索组件收集到的值转换成列表接口的查询参数 */
function buildListParams(values: SearchValues): SyncTaskListParams {
  const range = values.createdDateRange as [Dayjs | null, Dayjs | null] | null | undefined
  const [start, end] = Array.isArray(range) ? range : [null, null]
  return {
    status: values.status || undefined,
    taskType: values.taskType || undefined,
    // 只传日期时，后端会把 endTime 视为覆盖当天全天
    startTime: start ? start.format('YYYY-MM-DD') : undefined,
    endTime: end ? end.format('YYYY-MM-DD') : undefined,
  }
}

const baseColumns: NonNullable<TableProps<SyncTaskSnapshot>['columns']> = [
  {
    title: '任务号',
    dataIndex: 'taskNo',
    width: 164,
    render: (value: string) => <span className="task-no">{value}</span>,
  },
  {
    title: '任务名称',
    dataIndex: 'taskName',
    width: 110,
    ellipsis: { showTitle: false },
    render: (value: string) => (
      <Tooltip title={value} placement="topLeft">
        <span>{value}</span>
      </Tooltip>
    ),
  },
  {
    title: '任务类型',
    dataIndex: 'taskTypeLabel',
    width: 106,
    render: (value: string, record) => {
      const meta = SYNC_TASK_TYPE_META[record.taskType as SyncTaskType]
      return <Tag color={meta?.color ?? 'purple'}>{value || meta?.label || record.taskType}</Tag>
    },
  },
  {
    title: '状态',
    dataIndex: 'status',
    width: 76,
    render: (value: string, record) => {
      const meta = SYNC_TASK_STATUS_META[value as SyncTaskStatus]
      const pausePending = value === 'RUNNING' && record.pausePending
      const tag = (
        <Tag color={pausePending ? 'warning' : (meta?.color ?? 'default')} style={{ marginInlineEnd: 0 }}>
          {pausePending ? '暂停中' : (meta?.label ?? value)}
        </Tag>
      )
      // 任务级错误信息（如失败汇总）挂在状态标签的悬浮提示上
      return record.errorMsg ? <Tooltip title={record.errorMsg}>{tag}</Tooltip> : tag
    },
  },
  {
    title: '明细进度',
    key: 'progress',
    width: 212,
    render: (_, record) => {
      const total = record.detailCount ?? 0
      const done = (record.successCount ?? 0) + (record.emptyCount ?? 0) + (record.failedCount ?? 0)
      const percent = total > 0 ? Math.min(100, Math.round((done / total) * 100)) : 0
      const hasFailed = (record.failedCount ?? 0) > 0
      const tooltip = [
        `明细总数：${formatNumber(total)}`,
        `成功：${formatNumber(record.successCount)}`,
        `空结果：${formatNumber(record.emptyCount)}`,
        `失败：${formatNumber(record.failedCount)}`,
        `待执行：${formatNumber(record.pendingCount)}`,
        `上游行数：${formatNumber(record.totalRows)}`,
        `入库行数：${formatNumber(record.savedRows)}`,
        `跳过行数：${formatNumber(record.skippedRows)}`,
      ].join('；')
      return (
        <Tooltip title={tooltip}>
          <div className="task-progress">
            <div className="task-progress__bar">
              <Progress
                percent={percent}
                size="small"
                showInfo={false}
                status={hasFailed ? 'exception' : record.status === 'RUNNING' ? 'active' : 'normal'}
                strokeColor={hasFailed ? undefined : { from: '#8B5CF6', to: '#EC4899' }}
              />
              <span className="task-progress__count">
                {formatNumber(done)}/{formatNumber(total)}
              </span>
            </div>
            <div className="task-progress__detail">
              成功 {formatNumber(record.successCount)} · 空 {formatNumber(record.emptyCount)} · 失败{' '}
              {formatNumber(record.failedCount)}
            </div>
          </div>
        </Tooltip>
      )
    },
  },
  {
    title: '数据窗口',
    key: 'dataWindow',
    width: 150,
    render: (_, record) => {
      const { dataStartDate, dataEndDate } = record
      if (!dataStartDate && !dataEndDate) return '-'
      let text = dataStartDate ?? dataEndDate ?? '-'
      if (dataStartDate && dataEndDate && dataStartDate !== dataEndDate) {
        text = `${dataStartDate} ~ ${dataEndDate}`
      }
      return <span className="task-date-range">{text}</span>
    },
  },
  {
    title: '创建时间',
    dataIndex: 'createdAt',
    width: 136,
    render: (value?: string | null) => <span className="task-time">{value ?? '-'}</span>,
  },
]

export default function TaskList() {
  const { message } = App.useApp()
  const [tasks, setTasks] = useState<SyncTaskSnapshot[]>([])
  const [loading, setLoading] = useState(false)
  const [current, setCurrent] = useState(1)
  const [pageSize, setPageSize] = useState(DEFAULT_PAGE_SIZE)
  const [total, setTotal] = useState(0)
  const [createOpen, setCreateOpen] = useState(false)
  // 正在执行开始 / 暂停操作的行，用于按钮 loading 与防重复点击
  const [actionLoading, setActionLoading] = useState<{ id: number; type: TaskActionType } | null>(
    null,
  )
  // 查看失败明细的任务；非空即打开弹窗
  const [failedTask, setFailedTask] = useState<SyncTaskSnapshot | null>(null)
  // 最近一次查询条件：翻页 / 改每页条数时复用，不丢筛选
  const lastValuesRef = useRef<SearchValues>({})
  // 请求序号：后发出的请求覆盖先发出的，避免慢响应把新结果冲掉
  const requestSeq = useRef(0)

  const loadTasks = useCallback(
    async (values: SearchValues, page: number, size: number) => {
      const seq = ++requestSeq.current
      lastValuesRef.current = values
      setLoading(true)
      try {
        const data = await fetchSyncTaskList({ ...buildListParams(values), page, size })
        if (seq !== requestSeq.current) return
        setTasks(data?.items ?? [])
        setTotal(data?.total ?? 0)
        setCurrent(data?.page ?? page)
        setPageSize(data?.size ?? size)
      } catch (error) {
        if (seq !== requestSeq.current) return
        message.error(error instanceof Error ? error.message : '查询任务列表失败')
      } finally {
        if (seq === requestSeq.current) setLoading(false)
      }
    },
    [message],
  )

  // 新条件查询 / 重置都回到第一页
  const handleSearch = useCallback(
    (values: SearchValues) => {
      void loadTasks(values, 1, pageSize)
    },
    [loadTasks, pageSize],
  )

  // 首次进入页面拉取最近任务
  useEffect(() => {
    void loadTasks({}, 1, DEFAULT_PAGE_SIZE)
  }, [loadTasks])

  const handlePageChange = (page: number, size: number) => {
    const nextSize = size || pageSize
    // 切换每页条数后页码从第一页重新开始
    const nextPage = nextSize !== pageSize ? 1 : page
    void loadTasks(lastValuesRef.current, nextPage, nextSize)
  }

  // 创建成功后新任务排在最前（按 id 倒序），回到第一页并沿用当前筛选条件刷新
  const handleCreated = () => {
    setCreateOpen(false)
    void loadTasks(lastValuesRef.current, 1, pageSize)
  }

  // 重试成功会生成新的重跑任务（排在最前），回到第一页刷新列表
  const handleRetried = () => {
    setFailedTask(null)
    void loadTasks(lastValuesRef.current, 1, pageSize)
  }

  // 开始 / 暂停 / 删除任务：调用接口后提示并刷新（删除当前页最后一条时回退到上一页）
  const runAction = useCallback(
    async (type: TaskActionType, task: SyncTaskSnapshot) => {
      setActionLoading({ id: task.id, type })
      try {
        if (type === 'start') {
          await startSyncTask(task.taskNo)
          message.success(`任务 ${task.taskNo} 已开始执行`)
        } else if (type === 'pause') {
          const snapshot = await pauseSyncTask(task.taskNo)
          message.success(
            snapshot?.pausePending
              ? `任务 ${task.taskNo} 正在暂停，当前明细执行完成后停止`
              : `任务 ${task.taskNo} 已暂停`,
          )
        } else {
          await deleteSyncTask(task.taskNo)
          message.success(`任务 ${task.taskNo} 已删除（已同步数据保留）`)
        }
        const nextPage =
          type === 'delete' && tasks.length <= 1 && current > 1 ? current - 1 : current
        await loadTasks(lastValuesRef.current, nextPage, pageSize)
      } catch (error) {
        message.error(error instanceof Error ? error.message : '任务操作失败')
      } finally {
        setActionLoading(null)
      }
    },
    [message, loadTasks, current, pageSize, tasks.length],
  )

  const columns = useMemo<NonNullable<TableProps<SyncTaskSnapshot>['columns']>>(
    () => [
      ...baseColumns,
      {
        title: '操作',
        key: 'action',
        width: 190,
        fixed: 'right',
        render: (_, record) => {
          const terminal = TERMINAL_STATUSES.includes(record.status)
          const hasFailed = (record.failedCount ?? 0) > 0
          const busy = actionLoading?.id === record.id
          const startEnabled = record.status === 'PENDING' || record.status === 'PAUSED'
          const pauseEnabled = record.status === 'RUNNING' && !record.pausePending
          // 执行中的任务不可删除（后台仍在写明细），需先暂停或等待结束
          const deleteDisabled = record.status === 'RUNNING'
          return (
            <div className="task-actions">
              {!terminal ? (
                <>
                  <Button
                    type="link"
                    size="small"
                    disabled={!startEnabled || busy}
                    loading={busy && actionLoading?.type === 'start'}
                    onClick={() => void runAction('start', record)}
                  >
                    开始
                  </Button>
                  <Button
                    type="link"
                    size="small"
                    disabled={!pauseEnabled || busy}
                    loading={busy && actionLoading?.type === 'pause'}
                    onClick={() => void runAction('pause', record)}
                  >
                    {record.pausePending ? '暂停中' : '暂停'}
                  </Button>
                </>
              ) : null}
              {hasFailed ? (
                <Button type="link" size="small" onClick={() => setFailedTask(record)}>
                  查看失败项
                </Button>
              ) : null}
              <Popconfirm
                title="确认删除该任务？"
                description="仅删除任务记录与明细，已同步的数据和同步水位都会保留。"
                okText="删除"
                cancelText="取消"
                okButtonProps={{ danger: true }}
                disabled={deleteDisabled || busy}
                onConfirm={() => void runAction('delete', record)}
              >
                <Button
                  type="link"
                  size="small"
                  danger
                  disabled={deleteDisabled || busy}
                  loading={busy && actionLoading?.type === 'delete'}
                >
                  删除
                </Button>
              </Popconfirm>
            </div>
          )
        },
      },
    ],
    [actionLoading, runAction],
  )

  return (
    <div className="task-list-page">
      <SearchWidget
        searchConfig={searchConfig}
        loading={loading}
        onSearch={handleSearch}
        extraButtons={() => (
          <Button type="primary" icon={<PlusOutlined />} onClick={() => setCreateOpen(true)}>
            新增任务
          </Button>
        )}
      />

      <Card
        className="page-card"
        title="任务列表"
        extra={<Typography.Text type="secondary">共 {total} 条</Typography.Text>}
      >
        <Table<SyncTaskSnapshot>
          rowKey="id"
          size="middle"
          loading={loading}
          columns={columns}
          dataSource={tasks}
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
          scroll={{ x: 1144 }}
          locale={{
            emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无任务" />,
          }}
        />
      </Card>

      <CreateTaskModal
        open={createOpen}
        onCreated={handleCreated}
        onCancel={() => setCreateOpen(false)}
      />

      <FailedDetailsModal
        open={failedTask !== null}
        task={failedTask}
        onCancel={() => setFailedTask(null)}
        onRetried={handleRetried}
      />
    </div>
  )
}
