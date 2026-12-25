/** 后端统一响应结构（StocktKtService GlobalResponseAdvice 包装） */
export interface ApiResult<T> {
  code: number
  success: boolean
  message: string
  timestamp: number
  data: T | null
}

/** 接口异常：携带后端业务码或 HTTP 状态码 */
export class ApiError extends Error {
  code: number

  constructor(code: number, message: string) {
    super(message)
    this.name = 'ApiError'
    this.code = code
  }
}

/** 追加参数（自动忽略 undefined / null / 空串） */
function appendParams(search: URLSearchParams, params?: object): void {
  if (!params) return
  Object.entries(params).forEach(([key, value]) => {
    if (value === undefined || value === null || value === '') return
    search.append(key, String(value))
  })
}

/** 拼接查询参数（自动忽略 undefined / null / 空串） */
function buildQuery(params?: object): string {
  const search = new URLSearchParams()
  appendParams(search, params)
  const query = search.toString()
  return query ? `?${query}` : ''
}

const API_BASE = '/api'

/** 统一请求：自动解包 ApiResult，业务失败抛出 ApiError */
async function request<T>(path: string, init: RequestInit): Promise<T> {
  let response: Response
  try {
    response = await fetch(`${API_BASE}${path}`, init)
  } catch (err) {
    // 主动取消的请求原样抛出，交由调用方忽略，不当作网络异常提示
    if (init.signal?.aborted) throw err
    throw new ApiError(-1, '网络异常，请确认后端服务是否已启动')
  }

  let result: ApiResult<T> | null = null
  try {
    result = (await response.json()) as ApiResult<T>
  } catch {
    // 非 JSON 响应，下面统一按 HTTP 状态处理
  }

  if (!result) {
    throw new ApiError(
      response.status || -1,
      response.ok ? '响应数据格式异常' : `请求失败（HTTP ${response.status}）`,
    )
  }

  if (!response.ok || result.code !== 200 || !result.success) {
    throw new ApiError(
      result.code || response.status,
      result.message || `请求失败（HTTP ${response.status}）`,
    )
  }

  return result.data as T
}

/** GET 请求 */
export function httpGet<T>(path: string, params?: object, signal?: AbortSignal): Promise<T> {
  return request<T>(`${path}${buildQuery(params)}`, {
    method: 'GET',
    headers: { Accept: 'application/json' },
    signal,
  })
}

/** POST 请求（application/x-www-form-urlencoded，对应后端 @RequestParam） */
export function httpPost<T>(path: string, params?: object): Promise<T> {
  const body = new URLSearchParams()
  appendParams(body, params)
  return request<T>(path, {
    method: 'POST',
    headers: {
      Accept: 'application/json',
      'Content-Type': 'application/x-www-form-urlencoded;charset=UTF-8',
    },
    body: body.toString(),
  })
}
