import { httpGet, httpPost } from './http'

/** 同步任务状态（与后端 SyncTaskStatus 枚举一致） */
export type SyncTaskStatus =
  | 'PENDING'
  | 'RUNNING'
  | 'PAUSED'
  | 'SUCCESS'
  | 'PARTIAL_SUCCESS'
  | 'FAILED'
  | 'CANCELED'

/** 同步任务类型（与后端 SyncTaskType 枚举一致） */
export type SyncTaskType =
  | 'STOCK_BASIC'
  | 'PRICE_DAILY'
  | 'FINANCIAL_INDICATOR'
  | 'SHAREHOLDER_TOTAL'
  | 'SHARE_OUT_BONUS'
  | 'INCOME_STATEMENT'
  | 'BALANCE_SHEET'
  | 'CASHFLOW_STATEMENT'
  | 'INDUSTRY'
  | 'DERIVED_METRIC'

/** 同步任务快照（列表 / 状态接口统一出参） */
export interface SyncTaskSnapshot {
  id: number
  taskNo: string
  taskName: string
  taskType: SyncTaskType | string
  taskTypeLabel: string
  syncMode: string
  status: SyncTaskStatus | string
  dataStartDate?: string | null
  dataEndDate?: string | null
  detailCount: number
  successCount: number
  emptyCount: number
  failedCount: number
  pendingCount: number
  totalRows: number
  savedRows: number
  skippedRows: number
  attemptCount: number
  pausePending?: boolean
  retryOfTaskId?: number | null
  errorMsg?: string | null
  startedAt?: string | null
  finishedAt?: string | null
  createdAt?: string | null
  updatedAt?: string | null
}

/** 列表查询参数 */
export interface SyncTaskListParams {
  /** 状态过滤 */
  status?: SyncTaskStatus | string
  /** 任务类型过滤 */
  taskType?: SyncTaskType | string
  /** 创建时间起，格式 YYYY-MM-DD 或 YYYY-MM-DD HH:mm:ss */
  startTime?: string
  /** 创建时间止，只传日期时覆盖当天全天 */
  endTime?: string
  /** 页码，从 1 开始，默认 1 */
  page?: number
  /** 每页条数，默认 20，范围 1~100 */
  size?: number
}

/** 任务列表分页结果 */
export interface SyncTaskPage {
  total: number
  page: number
  size: number
  pages: number
  items: SyncTaskSnapshot[]
}

/**
 * 查询同步任务列表（按任务 id 倒序，分页）
 * GET /api/v2/reptile/sync-task/list
 */
export function fetchSyncTaskList(params: SyncTaskListParams = {}): Promise<SyncTaskPage> {
  return httpGet<SyncTaskPage>('/v2/reptile/sync-task/list', params)
}

/** 创建全量同步任务参数 */
export interface CreateSyncTaskParams {
  /** 任务名称，必填，最长 128 字符 */
  taskName: string
  /** 任务类型 */
  taskType: SyncTaskType | string
  /** 数据窗口开始日期 YYYYMMDD；除全市场快照类（STOCK_BASIC / INDUSTRY）外都支持，默认 20150101；股东户数/分红送股传了即按公告日区间更新（不传=按股票全量） */
  startDate?: string
  /** 数据窗口结束日期 YYYYMMDD；同上，默认今天（晚于今天按今天截断） */
  endDate?: string
}

/**
 * 创建全量同步任务（落 PENDING，需再调用 /start 才开始执行）
 * POST /api/v2/reptile/sync-task/create
 */
export function createSyncTask(params: CreateSyncTaskParams): Promise<SyncTaskSnapshot> {
  return httpPost<SyncTaskSnapshot>('/v2/reptile/sync-task/create', params)
}

/**
 * 开始 / 续跑同步任务
 * POST /api/v2/reptile/sync-task/start
 */
export function startSyncTask(taskNo: string): Promise<SyncTaskSnapshot> {
  return httpPost<SyncTaskSnapshot>('/v2/reptile/sync-task/start', { taskNo })
}

/** 水位（检查点）快照：按任务类型查询最近一次成功同步的水位 */
export interface SyncCheckpointSnapshot {
  /** 任务类型 / 数据域 */
  taskType: SyncTaskType | string
  /** 任务类型中文名 */
  taskTypeLabel: string
  /** 该类型是否支持按水位增量更新（除 STOCK_BASIC 外为 true；股东户数/分红送股默认全量，传日期即按公告日区间增量） */
  supportsIncremental: boolean
  /** 水位线语义：TRADE_DATE 交易日 / END_DATE 报告期末 / ANN_DATE 公告日 / SNAPSHOT 快照基准日 */
  cursorName?: string | null
  /** 最近一次成功覆盖到的业务日期（yyyy-MM-dd）；无记录为 null */
  cursorDate?: string | null
  /** 最近一次成功同步完成时间 */
  lastSuccessAt?: string | null
  /** 把水位推进到当前值的最新任务 id */
  lastTaskId?: number | null
  /** 水位记录最后更新时间 */
  updatedAt?: string | null
}

/**
 * 查询某任务类型的最近水位（供创建任务弹窗回填开始日期）
 * GET /api/v2/reptile/sync-task/checkpoint
 */
export function fetchSyncCheckpoint(taskType: string): Promise<SyncCheckpointSnapshot> {
  return httpGet<SyncCheckpointSnapshot>('/v2/reptile/sync-task/checkpoint', { taskType })
}

/**
 * 暂停同步任务（执行中调用只置暂停标志并返回 pausePending=true，当前明细跑完后停止）
 * POST /api/v2/reptile/sync-task/pause
 */
export function pauseSyncTask(taskNo: string): Promise<SyncTaskSnapshot> {
  return httpPost<SyncTaskSnapshot>('/v2/reptile/sync-task/pause', { taskNo })
}

/** 失败明细条目 */
export interface SyncTaskFailedDetailItem {
  id: number
  /** 任务内明细业务键，如 TS:600519.SH / 2026-12-24 */
  bizKey: string
  /** 股票维度对应的 TS 代码（按日期/期次展开的明细为 null） */
  tsCode?: string | null
  /** 业务日期（交易日/报告期末；按股票全历史为 null） */
  bizDate?: string | null
  /** 本次上游调用的入参快照（JSON 文本） */
  paramsJson?: string | null
  /** 该明细累计执行次数 */
  attemptCount: number
  /** 最近一次失败原因 */
  errorMsg?: string | null
  startedAt?: string | null
  finishedAt?: string | null
  /** 最近一次耗时（毫秒） */
  costMs: number
}

/** 失败明细分页结果 */
export interface SyncTaskFailedDetailPage {
  taskNo: string
  taskName: string
  taskStatus: SyncTaskStatus | string
  total: number
  page: number
  size: number
  pages: number
  items: SyncTaskFailedDetailItem[]
}

/** 失败明细查询参数 */
export interface SyncTaskFailedDetailParams {
  taskNo: string
  /** 页码，从 1 开始，默认 1 */
  page?: number
  /** 每页条数，默认 20，范围 1~200 */
  size?: number
}

/**
 * 查询任务失败明细（按明细 id 升序分页）
 * GET /api/v2/reptile/sync-task/failed-details
 */
export function fetchSyncTaskFailedDetails(
  params: SyncTaskFailedDetailParams,
): Promise<SyncTaskFailedDetailPage> {
  return httpGet<SyncTaskFailedDetailPage>('/v2/reptile/sync-task/failed-details', params)
}

/**
 * 重跑失败明细：基于原任务的 FAILED 明细新建一个 PENDING 重跑任务（需再调用 /start 开始）
 * POST /api/v2/reptile/sync-task/retry
 */
export function retrySyncTask(taskNo: string): Promise<SyncTaskSnapshot> {
  return httpPost<SyncTaskSnapshot>('/v2/reptile/sync-task/retry', { taskNo })
}

/**
 * 删除同步任务：只删除任务记录与明细，已同步的业务数据与水位保留
 * 执行中的任务会被后端拒绝（409），需先暂停或等待结束
 * POST /api/v2/reptile/sync-task/delete
 */
export function deleteSyncTask(taskNo: string): Promise<SyncTaskSnapshot> {
  return httpPost<SyncTaskSnapshot>('/v2/reptile/sync-task/delete', { taskNo })
}
