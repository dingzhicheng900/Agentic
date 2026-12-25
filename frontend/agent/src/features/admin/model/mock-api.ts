import { adminCopy } from '../copy'
import {
  SERVICES,
  buildSessions,
  buildToolUsage,
  buildTrend,
  buildUsers,
} from './mock-data'
import { querySessions } from './session-query'
import type {
  AdminSession,
  AdminUser,
  DateRange,
  PageResult,
  ServiceState,
  SessionQuery,
  ToolUsage,
  TrendOverview,
} from './types'

/**
 * 模拟接口：形状对齐真实的 API 层（返回 Promise、会失败、有业务错误码），只是数据来自本地内存。
 * 页面组件只认这里的函数，接入后端时把实现换成 shared/api/http 的调用即可，组件不用改。
 */

/** 模拟接口可能返回的业务错误码 */
export type MockErrorCode =
  /** 失败注入：演示错误态用，重试即成功 */
  | 'MOCK_FAILURE'
  /** 要删除的会话里有进行中的，整批不删 */
  | 'SESSION_RUNNING'

export class MockApiError extends Error {
  code: MockErrorCode

  constructor(code: MockErrorCode, message: string) {
    super(message)
    this.name = 'MockApiError'
    this.code = code
  }
}

type MockConfig = {
  minLatencyMs: number
  maxLatencyMs: number
  /** 为 true 时每个不同请求的第一次都失败 */
  failFirstAttempt: boolean
  /** 取「现在」的方式；测试里换成固定时刻，数据就不随真实日期漂移 */
  now: () => number
}

let config: MockConfig = {
  minLatencyMs: 300,
  maxLatencyMs: 600,
  failFirstAttempt: false,
  now: Date.now,
}
/** 开启失败注入后，记下已经失败过一次的请求；同一个请求第二次起正常返回 */
const failedOnce = new Set<string>()
/** 每个请求已经发过几次 */
const attempts = new Map<string, number>()
/** 会话存在模块内存里：删除在本次页面生命周期内生效，刷新还原 */
let sessions: AdminSession[] = buildSessions(Date.now())

/** 调整模拟接口的行为。例：configureMockApi({ minLatencyMs: 0, maxLatencyMs: 0 })  // 测试里不等延迟 */
export function configureMockApi(patch: Partial<MockConfig> = {}) {
  config = { ...config, ...patch }
  failedOnce.clear()
  attempts.clear()
}

/** 把会话数据还原成初始状态（按接口当前的时钟生成） */
export function resetMockSessions() {
  sessions = buildSessions(config.now())
}

// 演示错误态：地址栏带 ?mockFail=1 时，每个不同请求的第一次都失败，点「重试」即成功
if (typeof location !== 'undefined' && new URLSearchParams(location.search).has('mockFail')) {
  config = { ...config, failFirstAttempt: true }
}

function delay(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms))
}

/** 失败注入时，同一请求第二次起的延迟：要明显短于第一次，见 request 里的说明 */
const RETRY_LATENCY_MS = 60

/**
 * 模拟一次请求：先等一段网络延迟，再（按需）失败一次，最后同步算出结果。
 * 开启失败注入时，同一请求的第二次起走很短的延迟：开发模式的 StrictMode 会把同一个请求连发两次
 * （第一次的结果会被丢弃），两次延迟都是随机的话，「活着的那一次」不一定先失败，错误态就时有时无；
 * 让后发的那次一定先返回，错误态才稳定可见，用户的重试也更快成功。
 */
async function request<T>(key: string, run: () => T): Promise<T> {
  const attempt = (attempts.get(key) ?? 0) + 1
  attempts.set(key, attempt)
  const span = Math.max(0, config.maxLatencyMs - config.minLatencyMs)
  const fast = config.failFirstAttempt && attempt > 1
  await delay(fast ? RETRY_LATENCY_MS : config.minLatencyMs + Math.random() * span)
  if (config.failFirstAttempt && !failedOnce.has(key)) {
    failedOnce.add(key)
    throw new MockApiError('MOCK_FAILURE', adminCopy.mockFailure)
  }
  return run()
}

const rangeKey = (range: DateRange) => `${range.start}:${range.end}`

export const adminApi = {
  /** 指标与趋势：范围内的逐日数据、合计与上一周期 */
  trend: (range: DateRange): Promise<TrendOverview> =>
    request(`trend:${rangeKey(range)}`, () => buildTrend(range, config.now())),

  /** 范围内调用最多的前 limit 个工具 */
  toolUsage: (range: DateRange, limit = 8): Promise<ToolUsage[]> =>
    request(`tools:${rangeKey(range)}:${limit}`, () => buildToolUsage(range, config.now(), limit)),

  /** 最近注册的 limit 个用户 */
  recentUsers: (limit = 5): Promise<AdminUser[]> =>
    request(`users:${limit}`, () =>
      buildUsers(config.now())
        .sort((a, b) => b.createdAt - a.createdAt || a.username.localeCompare(b.username))
        .slice(0, limit),
    ),

  /** 各依赖服务的运行情况 */
  serviceStatus: (): Promise<ServiceState[]> => request('services', () => [...SERVICES]),

  sessions: {
    /** 最近会话分页列表 */
    list: (query: SessionQuery): Promise<PageResult<AdminSession>> =>
      request(
        `sessions:${query.keyword.trim()}:${query.status}:${query.page}:${query.pageSize}`,
        () => querySessions(sessions, query),
      ),

    /** 删除会话，返回实际删掉的个数；其中含进行中的会话时整批不删 */
    remove: (ids: readonly string[]): Promise<number> =>
      request(`remove:${ids.join(',')}`, () => {
        const hitsRunning = sessions.some(
          (session) => ids.includes(session.id) && session.status === 'running',
        )
        if (hitsRunning) throw new MockApiError('SESSION_RUNNING', adminCopy.runningProtected)
        const before = sessions.length
        sessions = sessions.filter((session) => !ids.includes(session.id))
        return before - sessions.length
      }),
  },
}
