/**
 * 跨领域共用的响应形状。
 * 后端把所有 JSON 响应包进统一信封（ApiResult），前端 `api<T>()` 负责解包；
 * SSE（/api/agui）不走信封，Actuator 也不包装。
 */

/** 错误码字面量，镜像后端 `exception/ErrorCode` 的枚举名——后端加/改枚举要同步这里 */
export type ErrorCode =
  | 'UNAUTHORIZED'
  | 'INVALID_CREDENTIALS'
  | 'INVALID_PARAMETER'
  | 'USERNAME_TAKEN'
  | 'EMPTY_MESSAGE'
  | 'ACTION_TOO_LARGE'
  | 'INVALID_RUN_INPUT'
  | 'SESSION_NOT_FOUND'
  | 'ENDPOINT_NOT_FOUND'
  | 'METHOD_NOT_ALLOWED'
  | 'SESSION_BUSY'
  | 'UNSUPPORTED_MEDIA_TYPE'
  | 'INTERNAL_ERROR'

/** 成功信封：code 恒为 OK，message 恒为 ok；无返回体接口的 data 是 null */
export type ApiSuccess<T> = {
  code: 'OK'
  message: string
  data: T
}

/** 失败信封：code 为 ErrorCode，message 可直接展示，traceId 供日志排障（与响应头 X-Trace-Id 一致） */
export type ApiFailure = {
  code: ErrorCode
  message: string
  data: null
  traceId?: string
}
