import type { SyncTaskStatus, SyncTaskType } from '../api/syncTask'

/** 任务状态展示配置（顺序即下拉选项顺序，与后端枚举一致） */
export const SYNC_TASK_STATUS_META: Record<SyncTaskStatus, { label: string; color: string }> = {
  PENDING: { label: '等待开始', color: 'default' },
  RUNNING: { label: '执行中', color: 'processing' },
  PAUSED: { label: '已暂停', color: 'warning' },
  SUCCESS: { label: '成功', color: 'success' },
  PARTIAL_SUCCESS: { label: '部分成功', color: 'orange' },
  FAILED: { label: '失败', color: 'error' },
  CANCELED: { label: '已取消', color: 'default' },
}

/** 任务类型展示配置（顺序即下拉选项顺序，与后端枚举一致） */
export const SYNC_TASK_TYPE_META: Record<SyncTaskType, { label: string; color: string }> = {
  STOCK_BASIC: { label: '股票基础信息', color: 'blue' },
  PRICE_DAILY: { label: '每日指标', color: 'purple' },
  FINANCIAL_INDICATOR: { label: '关键指标', color: 'magenta' },
  SHAREHOLDER_TOTAL: { label: '历史股东户数', color: 'cyan' },
  SHARE_OUT_BONUS: { label: '分红送股', color: 'gold' },
}

export const SYNC_TASK_STATUS_OPTIONS = (Object.keys(SYNC_TASK_STATUS_META) as SyncTaskStatus[]).map(
  (value) => ({ value, label: SYNC_TASK_STATUS_META[value].label }),
)

export const SYNC_TASK_TYPE_OPTIONS = (Object.keys(SYNC_TASK_TYPE_META) as SyncTaskType[]).map(
  (value) => ({ value, label: SYNC_TASK_TYPE_META[value].label }),
)

/** 支持按时间窗口（startDate / endDate）展开明细的任务类型，其余类型传时间参数会被后端 400 拒绝 */
export const SYNC_TASK_DATE_RANGE_TYPES: SyncTaskType[] = ['PRICE_DAILY', 'FINANCIAL_INDICATOR']

/** 某任务类型是否接收开始 / 结束日期 */
export function taskTypeNeedsDateRange(taskType?: string | null): boolean {
  return SYNC_TASK_DATE_RANGE_TYPES.includes(taskType as SyncTaskType)
}
