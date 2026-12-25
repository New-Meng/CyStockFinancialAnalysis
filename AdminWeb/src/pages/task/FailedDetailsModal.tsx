import { useCallback, useEffect, useRef, useState } from 'react'
import { App, Button, Empty, Modal, Table, Tag, Tooltip, Typography, type TableProps } from 'antd'
import { RedoOutlined } from '@ant-design/icons'
import {
  fetchSyncTaskFailedDetails,
  retrySyncTask,
  type SyncTaskFailedDetailItem,
  type SyncTaskSnapshot,
  type SyncTaskStatus,
} from '../../api/syncTask'
import { SYNC_TASK_STATUS_META } from '../../constants/syncTask'

const DEFAULT_PAGE_SIZE = 20
const PAGE_SIZE_OPTIONS = [10, 20, 50, 100]
/** 仅已结束（部分成功 / 失败）且存在失败明细的任务可重跑，与后端 /retry 校验保持一致 */
const RETRYABLE_STATUSES: string[] = ['PARTIAL_SUCCESS', 'FAILED']

interface FailedDetailsModalProps {
  open: boolean
  task: SyncTaskSnapshot | null
  onCancel: () => void
  /** 重试创建重跑任务成功后回调，由父组件关闭弹窗并刷新列表 */
  onRetried: (newTask: SyncTaskSnapshot) => void
}

function formatCost(ms?: number | null): string {
  if (ms === undefined || ms === null) return '-'
  return ms < 1000 ? `${ms} ms` : `${(ms / 1000).toFixed(2)} s`
}

/**
 * 失败明细弹窗
 *
 * 分页展示某任务的失败明细（业务键 / 股票代码 / 业务日期 / 失败原因 / 耗时等），
 * 顶部提供「重试」按钮：调用 /retry 基于失败明细新建重跑任务（PENDING），由父组件刷新列表。
 */
export default function FailedDetailsModal({
  open,
  task,
  onCancel,
  onRetried,
}: FailedDetailsModalProps) {
  const { message } = App.useApp()
  const [items, setItems] = useState<SyncTaskFailedDetailItem[]>([])
  const [loading, setLoading] = useState(false)
  const [current, setCurrent] = useState(1)
  const [pageSize, setPageSize] = useState(DEFAULT_PAGE_SIZE)
  const [total, setTotal] = useState(0)
  const [taskStatus, setTaskStatus] = useState<string | undefined>(undefined)
  const [retrying, setRetrying] = useState(false)
  // 请求序号：快速翻页时丢弃过期响应
  const requestSeq = useRef(0)

  const taskNo = task?.taskNo

  const loadDetails = useCallback(
    async (no: string, page: number, size: number) => {
      const seq = ++requestSeq.current
      setLoading(true)
      try {
        const data = await fetchSyncTaskFailedDetails({ taskNo: no, page, size })
        if (seq !== requestSeq.current) return
        setItems(data?.items ?? [])
        setTotal(data?.total ?? 0)
        setCurrent(data?.page ?? page)
        setPageSize(data?.size ?? size)
        if (data?.taskStatus) setTaskStatus(data.taskStatus)
      } catch (error) {
        if (seq !== requestSeq.current) return
        message.error(error instanceof Error ? error.message : '查询失败明细失败')
      } finally {
        if (seq === requestSeq.current) setLoading(false)
      }
    },
    [message],
  )

  // 打开弹窗 / 切换任务时重置到第一页并拉取失败明细
  useEffect(() => {
    if (!open || !taskNo) return
    setItems([])
    setTotal(0)
    setCurrent(1)
    setPageSize(DEFAULT_PAGE_SIZE)
    setTaskStatus(task?.status)
    void loadDetails(taskNo, 1, DEFAULT_PAGE_SIZE)
    return () => {
      requestSeq.current += 1
    }
  }, [open, taskNo, task?.status, loadDetails])

  const handlePageChange = (page: number, size: number) => {
    if (!taskNo) return
    const nextSize = size || pageSize
    // 切换每页条数后页码从第一页重新开始
    const nextPage = nextSize !== pageSize ? 1 : page
    void loadDetails(taskNo, nextPage, nextSize)
  }

  const handleRetry = async () => {
    if (!task) return
    setRetrying(true)
    try {
      const newTask = await retrySyncTask(task.taskNo)
      message.success(`已创建重跑任务：${newTask.taskNo}（等待开始）`)
      setRetrying(false)
      onRetried(newTask)
    } catch (error) {
      message.error(error instanceof Error ? error.message : '重试失败')
      setRetrying(false)
    }
  }

  const canRetry = !!taskStatus && RETRYABLE_STATUSES.includes(taskStatus)
  const statusMeta = taskStatus ? SYNC_TASK_STATUS_META[taskStatus as SyncTaskStatus] : undefined

  const columns: NonNullable<TableProps<SyncTaskFailedDetailItem>['columns']> = [
    {
      title: '序号',
      key: 'index',
      width: 60,
      align: 'center',
      render: (_, __, index) => (current - 1) * pageSize + index + 1,
    },
    {
      title: '业务键',
      dataIndex: 'bizKey',
      width: 190,
      ellipsis: { showTitle: false },
      render: (value: string) => (
        <Tooltip title={value} placement="topLeft">
          <span className="failed-detail-key">{value}</span>
        </Tooltip>
      ),
    },
    {
      title: '股票代码',
      dataIndex: 'tsCode',
      width: 104,
      render: (value?: string | null) => value || '-',
    },
    {
      title: '业务日期',
      dataIndex: 'bizDate',
      width: 104,
      render: (value?: string | null) => value || '-',
    },
    {
      title: '执行次数',
      dataIndex: 'attemptCount',
      width: 84,
      align: 'center',
      render: (value?: number | null) => value ?? '-',
    },
    {
      title: '失败原因',
      dataIndex: 'errorMsg',
      ellipsis: { showTitle: false },
      render: (value?: string | null) =>
        value ? (
          <Tooltip title={value} placement="topLeft">
            <span className="failed-detail-error">{value}</span>
          </Tooltip>
        ) : (
          '-'
        ),
    },
    {
      title: '最近耗时',
      dataIndex: 'costMs',
      width: 92,
      align: 'right',
      render: (value?: number | null) => formatCost(value),
    },
    {
      title: '最近失败时间',
      dataIndex: 'finishedAt',
      width: 148,
      render: (value?: string | null) => <span className="task-time">{value ?? '-'}</span>,
    },
  ]

  return (
    <Modal
      open={open}
      title="失败明细"
      width={1040}
      centered
      destroyOnHidden
      maskClosable={!retrying}
      onCancel={() => {
        if (!retrying) onCancel()
      }}
      footer={
        <Button disabled={retrying} onClick={onCancel}>
          关闭
        </Button>
      }
    >
      <div className="failed-details">
        <div className="failed-details__toolbar">
          <div className="failed-details__summary">
            <div className="failed-details__name">
              <span>{task?.taskName ?? '-'}</span>
              {statusMeta ? <Tag color={statusMeta.color}>{statusMeta.label}</Tag> : null}
            </div>
            <Typography.Text type="secondary" className="failed-details__meta">
              任务号：<span className="task-no">{task?.taskNo ?? '-'}</span> · 失败明细 {total} 条
            </Typography.Text>
          </div>
          <Tooltip
            title={
              canRetry ? undefined : '仅已结束（部分成功 / 失败）且存在失败明细的任务可重试'
            }
          >
            <span>
              <Button
                type="primary"
                icon={<RedoOutlined />}
                loading={retrying}
                disabled={!canRetry}
                onClick={() => void handleRetry()}
              >
                重试
              </Button>
            </span>
          </Tooltip>
        </div>

        <Table<SyncTaskFailedDetailItem>
          rowKey="id"
          size="small"
          loading={loading}
          columns={columns}
          dataSource={items}
          scroll={{ x: 960, y: 360 }}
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
          locale={{
            emptyText: (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无失败明细" />
            ),
          }}
        />
      </div>
    </Modal>
  )
}
