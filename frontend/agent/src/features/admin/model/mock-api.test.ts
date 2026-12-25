import { beforeEach, describe, expect, it } from 'vitest'
import { SESSION_COUNT } from './mock-data'
import { adminApi, configureMockApi, resetMockSessions } from './mock-api'
import { addDays, presetRange } from './range'
import type { SessionQuery } from './types'

// 2026-12-16 是周三，10:30
const NOW = new Date(2026, 11, 16, 10, 30).getTime()
const today = new Date(2026, 11, 16).getTime()

const listAll = (overrides: Partial<Parameters<typeof adminApi.sessions.list>[0]> = {}) =>
  adminApi.sessions.list({ keyword: '', status: 'all', page: 1, pageSize: SESSION_COUNT, ...overrides })

beforeEach(() => {
  configureMockApi({ minLatencyMs: 0, maxLatencyMs: 0, failFirstAttempt: false, now: () => NOW })
  resetMockSessions()
})

describe('adminApi.sessions', () => {
  it('按最后活跃时间倒序分页，total 是过滤后的总数', async () => {
    const page = await adminApi.sessions.list({
      keyword: '',
      status: 'all',
      page: 1,
      pageSize: 8,
    })
    expect(page.items).toHaveLength(8)
    expect(page.total).toBe(SESSION_COUNT)
    const times = page.items.map((session) => session.lastActiveAt)
    expect(times).toEqual([...times].sort((a, b) => b - a))
  })

  it('关键词同时匹配标题与用户名，状态可以单独筛', async () => {
    const first = (await listAll()).items[0]
    const byTitle = await listAll({ keyword: first.title })
    const byUser = await listAll({ keyword: first.username })
    expect(byTitle.total).toBeGreaterThan(0)
    expect(byTitle.items.every((session) => session.title.includes(first.title))).toBe(true)
    expect(byUser.items.map((session) => session.username)).toEqual(
      byUser.items.map(() => first.username),
    )

    const running = await listAll({ status: 'running' })
    expect(running.total).toBe(3)
    expect(running.items.every((session) => session.status === 'running')).toBe(true)
  })

  it('删除已结束的会话：返回删掉的个数，列表总数随之减少', async () => {
    const targets = (await listAll({ status: 'completed' })).items.slice(0, 3)
    const removed = await adminApi.sessions.remove(targets.map((session) => session.id))
    expect(removed).toBe(3)
    expect((await listAll()).total).toBe(SESSION_COUNT - 3)
    expect((await listAll({ keyword: targets[0].title })).items.some((s) => s.id === targets[0].id)).toBe(false)
  })

  it('要删的会话里有进行中的：整批不删，并说明原因', async () => {
    const running = (await listAll({ status: 'running' })).items[0]
    const completed = (await listAll({ status: 'completed' })).items[0]
    await expect(
      adminApi.sessions.remove([running.id, completed.id]),
    ).rejects.toMatchObject({ name: 'MockApiError', code: 'SESSION_RUNNING' })
    expect((await listAll()).total).toBe(SESSION_COUNT)
  })

  it('删不存在的 id 不报错，返回 0', async () => {
    expect(await adminApi.sessions.remove(['not-exist'])).toBe(0)
  })

  it('resetMockSessions 把删掉的数据还原', async () => {
    const target = (await listAll({ status: 'completed' })).items[0]
    await adminApi.sessions.remove([target.id])
    expect((await listAll()).items.some((session) => session.id === target.id)).toBe(false)

    resetMockSessions()

    expect((await listAll()).items.some((session) => session.id === target.id)).toBe(true)
  })
})

describe('失败注入', () => {
  it('同一个请求第一次失败、第二次成功；不同的请求各自失败一次', async () => {
    configureMockApi({ failFirstAttempt: true })
    const query: SessionQuery = { keyword: '', status: 'all', page: 1, pageSize: 8 }
    await expect(adminApi.sessions.list(query)).rejects.toMatchObject({
      code: 'MOCK_FAILURE',
    })
    await expect(adminApi.sessions.list(query)).resolves.toMatchObject({ total: SESSION_COUNT })

    await expect(adminApi.serviceStatus()).rejects.toMatchObject({ code: 'MOCK_FAILURE' })
    await expect(adminApi.serviceStatus()).resolves.toHaveLength(4)
  })

  it('关闭后不再失败', async () => {
    configureMockApi({ failFirstAttempt: true })
    configureMockApi({ failFirstAttempt: false })
    await expect(adminApi.serviceStatus()).resolves.toHaveLength(4)
  })
})

describe('adminApi 其余接口', () => {
  it('trend：范围逐日数据、合计与上一周期', async () => {
    const range = presetRange('7d', NOW)
    const overview = await adminApi.trend(range)
    expect(overview.range).toEqual(range)
    expect(overview.points).toHaveLength(7)
    expect(overview.points[6].day).toBe(today)
    expect(overview.previous.sessions).toBeGreaterThan(0)
  })

  it('toolUsage：按次数倒序取前若干个', async () => {
    const usage = await adminApi.toolUsage(presetRange('7d', NOW), 3)
    expect(usage).toHaveLength(3)
    expect(usage[0].count).toBeGreaterThanOrEqual(usage[1].count)
  })

  it('recentUsers：按注册时间倒序', async () => {
    const users = await adminApi.recentUsers(5)
    expect(users).toHaveLength(5)
    const times = users.map((user) => user.createdAt)
    expect(times).toEqual([...times].sort((a, b) => b - a))
  })

  it('数据起点之外的范围返回空数据', async () => {
    const empty = { start: addDays(today, -150), end: addDays(today, -120) }
    expect((await adminApi.trend(empty)).points).toEqual([])
    expect(await adminApi.toolUsage(empty)).toEqual([])
  })
})
