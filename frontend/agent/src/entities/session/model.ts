import { startOfLocalDay, startOfLocalWeek } from '@/shared/lib/format'
import type { SessionView } from './types'

/** 会话列表的时间分组键；中文标题在 features/sessions/copy.ts，entities 不放界面文案 */
export type SessionGroupKey = 'today' | 'week' | 'earlier'

export type SessionGroup = {
  key: SessionGroupKey
  sessions: SessionView[]
}

/** 分组顺序固定，空组不产出 */
export const SESSION_GROUP_ORDER: readonly SessionGroupKey[] = ['today', 'week', 'earlier']

/**
 * 按 updatedAt（毫秒时间戳）分组：今天 / 本周（本周一到今天之前）/ 更早。
 * 排序一律用 updatedAt，不能用 id——uuid 无时序（见仓库根 AGENTS.md「webagent」一节）。
 * 组内保持入参顺序（后端已按 updatedAt 倒序返回），不再二次排序。
 * 分组边界按本地时区的日历日算，避免 UTC 偏移把「今天早上」划进昨天。
 */
export function groupSessionsByTime(
  sessions: readonly SessionView[],
  now: number = Date.now(),
): SessionGroup[] {
  const todayStart = startOfLocalDay(now)
  const weekStart = startOfLocalWeek(now)
  const buckets: Record<SessionGroupKey, SessionView[]> = { today: [], week: [], earlier: [] }

  for (const session of sessions) {
    const updatedAt = session.updatedAt
    if (updatedAt >= todayStart) buckets.today.push(session)
    else if (updatedAt >= weekStart) buckets.week.push(session)
    else buckets.earlier.push(session)
  }

  return SESSION_GROUP_ORDER.filter((key) => buckets[key].length > 0).map((key) => ({
    key,
    sessions: buckets[key],
  }))
}

/** 本地标题过滤：大小写不敏感，去掉首尾空白；关键词为空时原样返回 */
export function filterSessionsByTitle(
  sessions: readonly SessionView[],
  keyword: string,
): SessionView[] {
  const needle = keyword.trim().toLowerCase()
  if (!needle) return [...sessions]
  return sessions.filter((session) => session.title.toLowerCase().includes(needle))
}
