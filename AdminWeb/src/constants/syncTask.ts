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
  INCOME_STATEMENT: { label: '利润表', color: 'geekblue' },
  BALANCE_SHEET: { label: '资产负债表', color: 'lime' },
  CASHFLOW_STATEMENT: { label: '现金流量表', color: 'volcano' },
  INDUSTRY: { label: '申万行业', color: 'green' },
  DERIVED_METRIC: { label: '衍生指标', color: 'orange' },
}

export const SYNC_TASK_STATUS_OPTIONS = (Object.keys(SYNC_TASK_STATUS_META) as SyncTaskStatus[]).map(
  (value) => ({ value, label: SYNC_TASK_STATUS_META[value].label }),
)

export const SYNC_TASK_TYPE_OPTIONS = (Object.keys(SYNC_TASK_TYPE_META) as SyncTaskType[]).map(
  (value) => ({ value, label: SYNC_TASK_TYPE_META[value].label }),
)

/** 必须按时间窗口展开的任务类型；其余类型（全市场快照类 STOCK_BASIC / INDUSTRY）传时间参数会被后端 400 拒绝 */
export const SYNC_TASK_DATE_RANGE_TYPES: SyncTaskType[] = [
  'PRICE_DAILY',
  'FINANCIAL_INDICATOR',
  'INCOME_STATEMENT',
  'BALANCE_SHEET',
  'CASHFLOW_STATEMENT',
  'DERIVED_METRIC',
]

/** 可选时间窗口的任务类型（弹窗里用开关控制是否展示日期选择）：不传日期 = 按股票逐只全量，传日期 = 按公告日逐日区间更新 */
export const SYNC_TASK_OPTIONAL_RANGE_TYPES: SyncTaskType[] = [
  'SHAREHOLDER_TOTAL',
  'SHARE_OUT_BONUS',
]

/** 某任务类型是否接收开始 / 结束日期（必填日期类，始终展示日期选择） */
export function taskTypeNeedsDateRange(taskType?: string | null): boolean {
  return SYNC_TASK_DATE_RANGE_TYPES.includes(taskType as SyncTaskType)
}

/** 某任务类型是否为「可选时间窗口」（开关控制是否展示日期选择） */
export function taskTypeOptionalDateRange(taskType?: string | null): boolean {
  return SYNC_TASK_OPTIONAL_RANGE_TYPES.includes(taskType as SyncTaskType)
}

/** 各时间范围类任务的窗口口径说明（展示在新增任务弹窗的日期选择下方） */
export const SYNC_TASK_DATE_RANGE_HINT: Partial<Record<SyncTaskType, string>> = {
  PRICE_DAILY: '按交易日展开，窗口取区间内的工作日；任务成功后水位记为窗口止日，下次自动回填。',
  FINANCIAL_INDICATOR: '按季度末报告期展开；任务成功后水位记为最后报告期末，下次自动回填。',
  INCOME_STATEMENT:
    '按股票逐只同步（合并报表 + 单季合并）；日期为报告期区间，成功后水位记为窗口止日，下次回填为开始日期。',
  BALANCE_SHEET:
    '按股票逐只同步（合并报表 + 单季合并）；日期为公告日区间，成功后水位记为窗口止日，下次回填为开始日期。',
  CASHFLOW_STATEMENT:
    '按股票逐只同步（合并报表 + 单季合并）；日期为公告日区间，成功后水位记为窗口止日，下次回填为开始日期。',
  SHAREHOLDER_TOTAL:
    '按公告日逐日展开更新（每天一条全市场调用）；成功后水位记为窗口止日，下次自动回填。',
  SHARE_OUT_BONUS:
    '按公告日逐日展开更新（每天两条：ann_date 与 imp_ann_date 双通道）；成功后水位记为窗口止日，下次自动回填。',
  DERIVED_METRIC:
    '纯本地重算，不调上游：按季度末报告期展开，从本地分红送股、利润表与每日指标重算分红总额（元，税前）与分红率（%）；可反复重跑，不推进水位。',
}
