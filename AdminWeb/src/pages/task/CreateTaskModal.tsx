import { useEffect, useState } from 'react'
import { App, Col, DatePicker, Form, Input, Modal, Row, Select, Switch, Typography } from 'antd'
import dayjs, { type Dayjs } from 'dayjs'
import { createSyncTask, fetchSyncCheckpoint, type SyncTaskSnapshot, type SyncTaskType } from '../../api/syncTask'
import {
  SYNC_TASK_DATE_RANGE_HINT,
  SYNC_TASK_TYPE_OPTIONS,
  taskTypeNeedsDateRange,
  taskTypeOptionalDateRange,
} from '../../constants/syncTask'

/** 与后端的默认时间窗口保持一致：不传开始日期默认 2015-01-01，结束日期默认今天 */
const DEFAULT_START_DATE = dayjs('2015-01-01')

interface CreateTaskModalProps {
  open: boolean
  /** 创建成功回调，由父组件负责关闭弹窗并刷新列表 */
  onCreated: (task: SyncTaskSnapshot) => void
  onCancel: () => void
}

interface CreateTaskFormValues {
  taskName: string
  taskType: string
  /** 可选时间窗口类任务（股东户数 / 分红送股）：true=按公告日区间增量，false=按股票逐只全量 */
  rangeEnabled?: boolean
  startDate?: Dayjs
  endDate?: Dayjs
}

/** 不允许选择今天之后的日期（后端对晚于今天的结束日期会截断为今天） */
function disableFuture(current: Dayjs): boolean {
  return !!current && current.isAfter(dayjs(), 'day')
}

/**
 * 新增同步任务弹窗
 *
 * 任务名称、任务类型必填；「每日指标」「关键指标」「利润表」「资产负债表」「现金流量表」「衍生指标」始终展示开始 / 结束日期；
 * 「历史股东户数」「分红送股」额外给一个开关（默认开启=增量）：开启才展示日期并按公告日区间更新，
 * 关闭则不传时间参数、按全市场股票逐只全量拉取；其余类型（股票基础信息、申万行业）不传时间参数，为全量快照。
 * 切换任务类型 / 打开增量开关时调用水位接口，把最近一次水位日回填到开始日期（无水位用默认 2015-01-01），
 * 结束日期保持默认当天；用户仍可手动修改，指定区间即覆盖该区间数据。
 * 三大报表的水位为上次任务窗口的结束日期，回填后本次从该日继续增量同步。
 */
export default function CreateTaskModal({ open, onCreated, onCancel }: CreateTaskModalProps) {
  const { message } = App.useApp()
  const [form] = Form.useForm<CreateTaskFormValues>()
  const [submitting, setSubmitting] = useState(false)
  const taskType = Form.useWatch('taskType', form)
  const startDate = Form.useWatch('startDate', form)
  const rangeEnabled = Form.useWatch('rangeEnabled', form)
  const isOptionalRange = taskTypeOptionalDateRange(taskType)
  // 可选时间窗口类：开关默认开启（true=增量展示日期）；关闭时不展示日期、不传时间参数（全量按股票）
  const showDateRange =
    taskTypeNeedsDateRange(taskType) || (isOptionalRange && rangeEnabled !== false)
  const dateRangeHint = showDateRange && taskType ? SYNC_TASK_DATE_RANGE_HINT[taskType as SyncTaskType] : undefined

  // 每次打开重置表单（弹窗内容关闭即销毁，但 Form 实例会保留上次的输入）
  useEffect(() => {
    if (!open) return
    form.resetFields()
    form.setFieldsValue({ startDate: DEFAULT_START_DATE, endDate: dayjs(), rangeEnabled: true })
  }, [open, form])

  // 切换到可选时间窗口类任务时，开关默认回到开启（增量）
  useEffect(() => {
    if (!open || !isOptionalRange) return
    form.setFieldValue('rangeEnabled', true)
  }, [open, taskType, isOptionalRange, form])

  // 任务类型切换时查询最近水位并回填开始日期（结束日期保持默认当天）；
  // cleanup 里标记 stale，丢弃快速切换类型时迟到的旧响应
  useEffect(() => {
    if (!open || !showDateRange || !taskType) return
    let stale = false
    fetchSyncCheckpoint(taskType)
      .then((checkpoint) => {
        if (stale) return
        // 水位日当天回填（重叠一天，补回当天盘中未发布被记空的数据）；无水位时退回默认开始日期
        form.setFieldValue('startDate', checkpoint.cursorDate ? dayjs(checkpoint.cursorDate) : DEFAULT_START_DATE)
        form.validateFields(['endDate']).catch(() => {})
      })
      .catch(() => {
        if (stale) return
        form.setFieldValue('startDate', DEFAULT_START_DATE)
        form.validateFields(['endDate']).catch(() => {})
      })
    return () => {
      stale = true
    }
  }, [open, taskType, showDateRange, form])

  const handleFinish = async (values: CreateTaskFormValues) => {
    setSubmitting(true)
    try {
      const task = await createSyncTask({
        taskName: values.taskName.trim(),
        taskType: values.taskType,
        // 时间参数仅对支持时间窗口的类型生效，且统一传 YYYYMMDD
        ...(showDateRange && values.startDate
          ? { startDate: values.startDate.format('YYYYMMDD') }
          : {}),
        ...(showDateRange && values.endDate ? { endDate: values.endDate.format('YYYYMMDD') } : {}),
      })
      message.success(`任务创建成功：${task.taskNo}`)
      setSubmitting(false)
      onCreated(task)
    } catch (error) {
      message.error(error instanceof Error ? error.message : '创建任务失败')
      setSubmitting(false)
    }
  }

  return (
    <Modal
      open={open}
      title="新增任务"
      width={520}
      okText="确定"
      cancelText="取消"
      confirmLoading={submitting}
      maskClosable={!submitting}
      destroyOnHidden
      onOk={() => form.submit()}
      onCancel={() => {
        if (!submitting) onCancel()
      }}
    >
      <Form<CreateTaskFormValues>
        form={form}
        layout="vertical"
        className="create-task-form"
        initialValues={{
          startDate: DEFAULT_START_DATE,
          endDate: dayjs(),
          rangeEnabled: true,
        }}
        onFinish={handleFinish}
      >
        <Form.Item
          name="taskName"
          label="任务名称"
          rules={[
            { required: true, whitespace: true, message: '请输入任务名称' },
            { max: 128, message: '任务名称不能超过 128 个字符' },
          ]}
        >
          <Input placeholder="请输入任务名称" maxLength={128} showCount allowClear />
        </Form.Item>

        <Form.Item
          name="taskType"
          label="任务类型"
          rules={[{ required: true, message: '请选择任务类型' }]}
        >
          <Select placeholder="请选择任务类型" options={SYNC_TASK_TYPE_OPTIONS} />
        </Form.Item>

        {isOptionalRange && taskType ? (
          <Form.Item
            name="rangeEnabled"
            label="按公告日区间更新（增量）"
            valuePropName="checked"
            extra="开启：按开始/结束日期逐日拉取公告（增量）；关闭：不传时间，按全市场股票逐只拉取全历史（全量）"
          >
            <Switch checkedChildren="增量" unCheckedChildren="全量" />
          </Form.Item>
        ) : null}

        {showDateRange ? (
          <>
            <Row gutter={16}>
              <Col span={12}>
                <Form.Item
                  name="startDate"
                  label="开始日期"
                  rules={[{ required: true, message: '请选择开始日期' }]}
                >
                  <DatePicker
                    style={{ width: '100%' }}
                    allowClear={false}
                    placeholder="请选择开始日期"
                    disabledDate={disableFuture}
                    onChange={() => {
                      // 开始日期后移时，重新校验结束日期是否仍不早于开始日期
                      form.validateFields(['endDate']).catch(() => {})
                    }}
                  />
                </Form.Item>
              </Col>
              <Col span={12}>
                <Form.Item
                  name="endDate"
                  label="结束日期"
                  dependencies={['startDate']}
                  rules={[
                    { required: true, message: '请选择结束日期' },
                    ({ getFieldValue }) => ({
                      validator: (_, value?: Dayjs) => {
                        const start = getFieldValue('startDate') as Dayjs | undefined
                        if (!value || !start || !value.isBefore(start, 'day')) {
                          return Promise.resolve()
                        }
                        return Promise.reject(new Error('结束日期不能早于开始日期'))
                      },
                    }),
                  ]}
                >
                  <DatePicker
                    style={{ width: '100%' }}
                    allowClear={false}
                    placeholder="请选择结束日期"
                    disabledDate={(current) =>
                      disableFuture(current) ||
                      (!!current && !!startDate && current.isBefore(startDate, 'day'))
                    }
                  />
                </Form.Item>
              </Col>
            </Row>
            {dateRangeHint ? (
              <Typography.Paragraph type="secondary" className="create-task-form__tip">
                {dateRangeHint}
              </Typography.Paragraph>
            ) : null}
          </>
        ) : isOptionalRange && taskType ? (
          <Typography.Paragraph type="secondary" className="create-task-form__tip">
            全量模式：按全市场股票逐只拉取全历史（不传时间参数）；任务成功后水位记为今天，下次开启增量自动回填。
          </Typography.Paragraph>
        ) : (
          taskType && (
            <Typography.Paragraph type="secondary" className="create-task-form__tip">
              该任务类型为全量快照，无需选择时间范围。
            </Typography.Paragraph>
          )
        )}
      </Form>
    </Modal>
  )
}
