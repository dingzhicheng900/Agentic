/**
 * 管理后台模拟数据的契约。后端目前没有管理接口，这些类型只为本地模拟服务存在；
 * 接入后端时以实际 DTO 为准。时间戳一律是毫秒（与现有 entities 一致）。
 */

export type AdminRole = 'admin' | 'member'

export type AdminUser = {
  id: string
  username: string
  /** 显示名，例如「张伟」 */
  displayName: string
  email: string
  role: AdminRole
  /** 注册时间 */
  createdAt: number
}

/** 进行中的会话在后台不能删除 */
export type AdminSessionStatus = 'running' | 'completed'

export type AdminSession = {
  id: string
  title: string
  /** 会话所有者的用户名 */
  username: string
  status: AdminSessionStatus
  messageCount: number
  toolCallCount: number
  /** 最后一条消息的时间 */
  lastActiveAt: number
}

/** 一天的用量。day 是本地时区当天 00:00 的毫秒时间戳 */
export type DayPoint = {
  day: number
  sessions: number
  messages: number
  /** 当天发起过对话的去重用户数 */
  activeUsers: number
  toolCalls: number
  /** 各工具的调用次数，合计等于 toolCalls */
  tools: Record<string, number>
}

export type RangePreset = '7d' | '14d' | '30d'

/** 统计范围：闭区间，首尾都是本地日 00:00 */
export type DateRange = {
  start: number
  end: number
}

/** 一个范围（或上一周期）内的合计 */
export type TrendTotals = {
  sessions: number
  messages: number
  /** 范围内发起过对话的去重用户数（估算） */
  activeUsers: number
  toolCalls: number
}

export type TrendOverview = {
  range: DateRange
  /** 范围内一天一项；范围内的每一天都没有数据时为空数组 */
  points: DayPoint[]
  totals: TrendTotals
  /** 紧挨在 range 之前的同长周期的合计 */
  previous: TrendTotals
}

export type ToolUsage = {
  /** 工具的原始名称，例如 execute */
  toolName: string
  /** 中文名，例如「执行命令」 */
  label: string
  count: number
}

export type ServiceState = {
  name: string
  /** 一句话补充，例如响应耗时或未启用的原因 */
  detail: string
  /** ok：运行正常；off：已停用，不算故障 */
  state: 'ok' | 'off'
}

export type SessionStatusFilter = 'all' | AdminSessionStatus

export type SessionQuery = {
  /** 按标题或用户名匹配；空串表示不过滤 */
  keyword: string
  status: SessionStatusFilter
  /** 从 1 开始 */
  page: number
  pageSize: number
}

export type PageResult<T> = {
  items: T[]
  /** 过滤后的总条数（不是本页条数） */
  total: number
  page: number
  pageSize: number
}
