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
  /** 数据窗口开始日期 YYYYMMDD；仅每日指标 / 关键指标支持，默认 20150101 */
  startDate?: string
  /** 数据窗口结束日期 YYYYMMDD；仅每日指标 / 关键指标支持，默认今天（晚于今天按今天截断） */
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

/**
 * 暂停同步任务（执行中调用只置暂停标志并返回 pausePending=true，当前明细跑完后停止）
 * POST /api/v2/reptile/sync-task/pause
 */
export function pauseSyncTask(taskNo: string): Promise<SyncTaskSnapshot> {
  return httpPost<SyncTaskSnapshot>('/v2/reptile/sync-task/pause', { taskNo })
}
