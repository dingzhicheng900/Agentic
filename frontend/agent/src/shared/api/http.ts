import type { ApiFailure, ApiSuccess, ErrorCode } from '@/shared/api/types'
import type { HttpAgentFetchFn } from '@ag-ui/client'

/**
 * 后端 API 基址。前端独立部署、与后端跨域，所以不能用相对路径。
 * 缺省按当前页面的协议和主机名拼 18080 端口：登录态 Cookie 是 SameSite=Lax，
 * 页面与 API 必须同主机名才带得上（localhost 与 127.0.0.1 是不同 site）。
 */
const configuredBase = import.meta.env.VITE_API_BASE_URL as string | undefined
const defaultBase =
  typeof location === 'undefined'
    ? 'http://127.0.0.1:18080'
    : `${location.protocol}//${location.hostname}:18080`

export const API_BASE = (configuredBase?.trim() || defaultBase).replace(/\/+$/, '')

/** code 字段在后端错误码之外的两个前端侧兜底值：请求没发出去 / 2xx 但信封不合法 */
export type ApiErrorCode = ErrorCode | 'NETWORK_ERROR' | 'BAD_RESPONSE'

export class ApiError extends Error {
  /** HTTP 状态码；0 表示请求没发到后端（网络不通） */
  status: number
  /** 错误码：后端信封里的 code；前端侧兜底场景给 NETWORK_ERROR / BAD_RESPONSE */
  code: ApiErrorCode
  /** 失败信封里的链路追踪 id（后端日志可按它检索）；前端侧兜底场景没有 */
  traceId?: string

  constructor(status: number, message: string, code: ApiErrorCode = status === 0 ? 'NETWORK_ERROR' : 'BAD_RESPONSE', traceId?: string) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.traceId = traceId
  }
}

type Listener = () => void
const unauthorizedListeners = new Set<Listener>()

/** 任意后端请求返回 401 时通知订阅者（AuthProvider 据此把登录态置为未登录），返回取消订阅函数 */
export function onUnauthorized(listener: Listener): () => void {
  unauthorizedListeners.add(listener)
  return () => {
    unauthorizedListeners.delete(listener)
  }
}

const isAbort = (e: unknown) => e instanceof Error && e.name === 'AbortError'

/**
 * 失败信封解码：message 须为非空字符串、code 须为字符串、traceId 须为字符串，取不到的字段丢弃。
 * 解析不出（比如网关返回的 HTML）退回状态码兜底文案。
 */
async function readError(res: Response): Promise<{ message: string; code?: string; traceId?: string }> {
  try {
    const body = (await res.json()) as Partial<ApiFailure>
    const fallback = `请求失败（HTTP ${res.status}）`
    const message = typeof body.message === 'string' && body.message ? body.message : fallback
    const code = typeof body.code === 'string' && body.code ? body.code : undefined
    const traceId = typeof body.traceId === 'string' && body.traceId ? body.traceId : undefined
    return { message, code, traceId }
  } catch {
    return { message: `请求失败（HTTP ${res.status}）` }
  }
}

/**
 * 所有后端请求共用的 fetch：跨域带 Cookie，非 2xx 转成带中文文案的 ApiError，401 广播未登录。
 * 中断（AbortError）原样抛出：@ag-ui/client 靠它识别「用户主动停止」，不能包装成普通错误。
 */
export async function apiFetch(url: string, init: RequestInit = {}): Promise<Response> {
  let res: Response
  try {
    res = await fetch(url, { ...init, credentials: 'include' })
  } catch (e) {
    if (isAbort(e)) throw e
    throw new ApiError(0, '无法连接后端，请确认服务已启动', 'NETWORK_ERROR')
  }
  if (res.status === 401) {
    unauthorizedListeners.forEach((listener) => listener())
  }
  if (!res.ok) {
    const { message, code, traceId } = await readError(res)
    throw new ApiError(res.status, message, (code as ApiErrorCode) ?? 'BAD_RESPONSE', traceId)
  }
  return res
}

/**
 * REST 调用：JSON 进 JSON 出，并解开统一信封——code === OK 才把 data 交出去；
 * 无返回体接口的 data 是 null，所以 api<void> 解出来是 null。SSE 流体不走这里。
 */
export async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const headers = new Headers(init.headers)
  if (init.body !== undefined && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json')
  }
  const res = await apiFetch(`${API_BASE}${path}`, { ...init, headers })
  const body = (await res.json()) as Partial<ApiSuccess<T>>
  if (body && body.code === 'OK') {
    return body.data as T
  }
  throw new ApiError(res.status, '响应格式不对，请稍后重试', 'BAD_RESPONSE')
}

/** 交给 @ag-ui/client 的 HttpAgent：SSE 端点同样要跨域带 Cookie，并复用上面的错误处理 */
export const aguiFetch: HttpAgentFetchFn = (url, init) => apiFetch(url, init)
