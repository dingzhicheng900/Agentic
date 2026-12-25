import { describe, expect, it } from 'vitest'
import {
  DATA_DAYS,
  SESSION_COUNT,
  SERVICES,
  USER_COUNT,
  buildDayPoint,
  buildSessions,
  buildToolUsage,
  buildTrend,
  buildUsers,
  splitToolCalls,
} from './mock-data'
import { addDays, presetRange } from './range'
import type { DayPoint } from './types'

// 2026-12-16 是周三，10:30
const now = new Date(2026, 11, 16, 10, 30).getTime()
const today = new Date(2026, 11, 16).getTime()
const HOUR_MS = 3_600_000

/** 线性同余伪随机：只为给 splitToolCalls 一个确定的序列 */
function sequence(seed: number): () => number {
  let state = seed
  return () => {
    state = (Math.imul(state, 1664525) + 1013904223) >>> 0
    return state / 2 ** 32
  }
}

/** 取某一天在给定时刻的用量；本该有数据却没有时直接让测试失败 */
function pointOf(day: number, at: number): DayPoint {
  const point = buildDayPoint(day, at)
  if (!point) throw new Error(`预期 ${day} 有数据`)
  return point
}

const sum = (points: readonly DayPoint[], pick: (point: DayPoint) => number) =>
  points.reduce((acc, point) => acc + pick(point), 0)

describe('buildUsers', () => {
  it('每次生成的结果相同', () => {
    expect(buildUsers(now)).toEqual(buildUsers(now))
  })

  it('数量、唯一性与取值范围', () => {
    const users = buildUsers(now)
    expect(users).toHaveLength(USER_COUNT)
    expect(new Set(users.map((user) => user.username)).size).toBe(USER_COUNT)
    expect(new Set(users.map((user) => user.id)).size).toBe(USER_COUNT)
    expect(users.every((user) => user.email === `${user.username}@example.com`)).toBe(true)
    expect(users.every((user) => user.createdAt <= now)).toBe(true)
    expect(users.every((user) => user.createdAt > now - DATA_DAYS * 86_400_000)).toBe(true)
    expect(users.some((user) => user.role === 'admin')).toBe(true)
    expect(users.some((user) => user.role === 'member')).toBe(true)
  })
})

describe('buildSessions', () => {
  it('数量与进行中的会话', () => {
    const sessions = buildSessions(now)
    expect(sessions).toHaveLength(SESSION_COUNT)
    expect(new Set(sessions.map((session) => session.id)).size).toBe(SESSION_COUNT)

    const running = sessions.filter((session) => session.status === 'running')
    expect(running).toHaveLength(3)
    // 进行中的会话最近还在活动
    expect(running.every((session) => now - session.lastActiveAt < 20 * 60_000)).toBe(true)
  })

  it('所有者都是已生成的用户', () => {
    const usernames = new Set(buildUsers(now).map((user) => user.username))
    expect(buildSessions(now).every((session) => usernames.has(session.username))).toBe(true)
  })
})

describe('splitToolCalls', () => {
  it.each([0, 1, 3, 7, 100, 1234])('总数 %i 时各工具合计正好等于总数', (total) => {
    const counts = splitToolCalls(total, sequence(42))
    expect(Object.values(counts).reduce((acc, count) => acc + count, 0)).toBe(total)
    expect(Object.values(counts).every((count) => Number.isInteger(count) && count > 0)).toBe(true)
  })

  it('同一个序列每次分得一样', () => {
    expect(splitToolCalls(50, sequence(7))).toEqual(splitToolCalls(50, sequence(7)))
  })
})

describe('buildDayPoint', () => {
  it('数据起点之内有数据，之外是 null', () => {
    expect(buildDayPoint(today, now)).not.toBeNull()
    expect(buildDayPoint(addDays(today, -(DATA_DAYS - 1)), now)).not.toBeNull()
    expect(buildDayPoint(addDays(today, -DATA_DAYS), now)).toBeNull()
    expect(buildDayPoint(addDays(today, 1), now)).toBeNull()
  })

  it('同一天每次生成的结果相同，周末明显少于工作日', () => {
    // 2026-12-15 是周二，2026-12-13 是周日；时刻取两天后，看到的是全天值
    const weekday = addDays(today, -1)
    const weekend = addDays(today, -3)
    expect(pointOf(weekday, addDays(weekday, 2))).toEqual(pointOf(weekday, addDays(weekday, 2)))
    expect(pointOf(weekend, addDays(weekend, 2)).sessions).toBeLessThan(
      pointOf(weekday, addDays(weekday, 2)).sessions,
    )
  })

  it('今天按已过的时间比例折算，不超过全天', () => {
    const someDay = addDays(today, -5)
    const early = pointOf(someDay, someDay + 6 * HOUR_MS)
    const late = pointOf(someDay, someDay + 20 * HOUR_MS)
    const full = pointOf(someDay, addDays(someDay, 1))
    expect(early.sessions).toBeLessThanOrEqual(late.sessions)
    expect(late.sessions).toBeLessThanOrEqual(full.sessions)
    expect(early.toolCalls).toBeLessThanOrEqual(full.toolCalls)
  })

  it('各工具的调用次数合计等于当天的总数', () => {
    const point = pointOf(addDays(today, -2), now)
    expect(Object.values(point.tools).reduce((acc, count) => acc + count, 0)).toBe(point.toolCalls)
  })
})

describe('buildTrend', () => {
  it('近 7 天：一天一项，合计等于逐日相加，上一周期同样有数据', () => {
    const overview = buildTrend(presetRange('7d', now), now)
    expect(overview.points).toHaveLength(7)
    expect(overview.points[0].day).toBe(addDays(today, -6))
    expect(overview.points[6].day).toBe(today)
    expect(overview.totals.sessions).toBe(sum(overview.points, (point) => point.sessions))
    expect(overview.totals.toolCalls).toBe(sum(overview.points, (point) => point.toolCalls))
    expect(overview.previous.sessions).toBeGreaterThan(0)
  })

  it('超出数据起点的范围是空的', () => {
    const overview = buildTrend({ start: addDays(today, -150), end: addDays(today, -120) }, now)
    expect(overview.points).toEqual([])
    expect(overview.totals).toEqual({ sessions: 0, messages: 0, activeUsers: 0, toolCalls: 0 })
  })

  it('活跃用户不超过用户总数，也不少于单日峰值（去重指标不能比某一天还少）', () => {
    for (const days of [1, 2, 7, 14, 30]) {
      const { points, totals } = buildTrend(
        { start: addDays(today, -(days - 1)), end: today },
        now,
      )
      const peak = Math.max(...points.map((point) => point.activeUsers))
      expect(points).toHaveLength(days)
      expect(totals.activeUsers).toBeGreaterThanOrEqual(peak)
      expect(totals.activeUsers).toBeLessThanOrEqual(USER_COUNT)
    }
  })
})

describe('buildToolUsage', () => {
  it('按次数倒序，带中文名', () => {
    const usage = buildToolUsage(presetRange('7d', now), now, 5)
    expect(usage).toHaveLength(5)
    expect(usage.map((item) => item.count)).toEqual(
      usage.map((item) => item.count).sort((a, b) => b - a),
    )
    expect(usage.every((item) => /^[\u4e00-\u9fa5]+$/.test(item.label))).toBe(true)
  })

  it('取全部工具时合计等于该范围的工具调用总数', () => {
    const range = presetRange('7d', now)
    const total = buildTrend(range, now).totals.toolCalls
    expect(buildToolUsage(range, now, 100).reduce((acc, item) => acc + item.count, 0)).toBe(total)
  })

  it('空范围内没有工具调用', () => {
    expect(
      buildToolUsage({ start: addDays(today, -150), end: addDays(today, -120) }, now),
    ).toEqual([])
  })
})

describe('SERVICES', () => {
  it('至少有一个正常、一个未启用', () => {
    expect(SERVICES.some((service) => service.state === 'ok')).toBe(true)
    expect(SERVICES.some((service) => service.state === 'off')).toBe(true)
  })
})
