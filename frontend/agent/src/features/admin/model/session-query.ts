import type { AdminSession, PageResult, SessionQuery, SessionStatusFilter } from './types'

/** 按最后活跃时间倒序（最新的在前）；时间相同按 id，保证每次刷新顺序稳定 */
export function sortSessions(sessions: readonly AdminSession[]): AdminSession[] {
  return [...sessions].sort(
    (a, b) => b.lastActiveAt - a.lastActiveAt || a.id.localeCompare(b.id),
  )
}

/**
 * 本地过滤：关键词匹配标题或用户名（大小写不敏感、去掉首尾空白），status 为 all 时不过滤状态。
 * 例：filterSessions(all, '周报', 'all')  →  标题或用户名含「周报」的会话
 */
export function filterSessions(
  sessions: readonly AdminSession[],
  keyword: string,
  status: SessionStatusFilter,
): AdminSession[] {
  const needle = keyword.trim().toLowerCase()
  return sessions.filter(
    (session) =>
      (status === 'all' || session.status === status) &&
      (!needle ||
        session.title.toLowerCase().includes(needle) ||
        session.username.toLowerCase().includes(needle)),
  )
}

/** 总页数：没有数据时是 0 */
export function totalPages(total: number, pageSize: number): number {
  return Math.ceil(total / pageSize)
}

/** 下拉框给回来的是字符串，用它收窄成状态筛选值 */
export function isSessionStatusFilter(value: string): value is SessionStatusFilter {
  return value === 'all' || value === 'running' || value === 'completed'
}

/** 页码收进有效范围：删数据后当前页可能越界，退到最后一个还有数据的页；没有数据时停在第一页 */
export function clampPage(page: number, total: number, pageSize: number): number {
  return Math.max(1, Math.min(page, totalPages(total, pageSize)))
}

/**
 * 会话列表查询：排序 → 过滤 → 取第 page 页。
 * 例：querySessions(all, { keyword: '', status: 'all', page: 2, pageSize: 8 })  →  第 9–16 条
 */
export function querySessions(
  sessions: readonly AdminSession[],
  query: SessionQuery,
): PageResult<AdminSession> {
  const matched = filterSessions(sortSessions(sessions), query.keyword, query.status)
  const page = Math.max(1, query.page)
  const offset = (page - 1) * query.pageSize
  return {
    items: matched.slice(offset, offset + query.pageSize),
    total: matched.length,
    page,
    pageSize: query.pageSize,
  }
}
