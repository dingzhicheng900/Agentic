import { describe, expect, it } from 'vitest'
import {
  clampPage,
  filterSessions,
  querySessions,
  sortSessions,
  totalPages,
} from './session-query'
import type { AdminSession } from './types'

const session = (
  id: string,
  lastActiveAt: number,
  overrides: Partial<AdminSession> = {},
): AdminSession => ({
  id,
  title: `会话 ${id}`,
  username: `user-${id}`,
  status: 'completed',
  messageCount: 2,
  toolCallCount: 0,
  lastActiveAt,
  ...overrides,
})

const base = new Date(2026, 11, 16, 10).getTime()

describe('sortSessions', () => {
  it('按最后活跃时间倒序，最新的在前', () => {
    const sorted = sortSessions([session('a', base), session('b', base + 1000)])
    expect(sorted.map((item) => item.id)).toEqual(['b', 'a'])
  })

  it('时间相同按 id 排，顺序稳定', () => {
    const sorted = sortSessions([session('z', base), session('a', base), session('m', base)])
    expect(sorted.map((item) => item.id)).toEqual(['a', 'm', 'z'])
  })

  it('不改动入参', () => {
    const source = [session('a', base), session('b', base + 1000)]
    sortSessions(source)
    expect(source.map((item) => item.id)).toEqual(['a', 'b'])
  })
})

describe('filterSessions', () => {
  const sessions = [
    session('a', base, { title: '周报结构梳理', username: 'zhangwei' }),
    session('b', base, { title: 'README 阅读', username: 'liyang', status: 'running' }),
    session('c', base, { title: '会议室预订', username: 'wangfang' }),
  ]

  it('关键词为空或全是空白时返回全部', () => {
    expect(filterSessions(sessions, '', 'all')).toHaveLength(3)
    expect(filterSessions(sessions, '   ', 'all')).toHaveLength(3)
  })

  it('关键词同时匹配标题与用户名，大小写不敏感', () => {
    expect(filterSessions(sessions, '周报', 'all').map((item) => item.id)).toEqual(['a'])
    expect(filterSessions(sessions, ' readme ', 'all').map((item) => item.id)).toEqual(['b'])
    expect(filterSessions(sessions, 'WANG', 'all').map((item) => item.id)).toEqual(['c'])
  })

  it('状态筛选与关键词可以叠加', () => {
    expect(filterSessions(sessions, '', 'running').map((item) => item.id)).toEqual(['b'])
    expect(filterSessions(sessions, '阅读', 'completed')).toEqual([])
    expect(filterSessions(sessions, '阅读', 'running').map((item) => item.id)).toEqual(['b'])
  })
})

describe('totalPages / clampPage', () => {
  it('没有数据时总页数是 0', () => {
    expect(totalPages(0, 8)).toBe(0)
    expect(totalPages(8, 8)).toBe(1)
    expect(totalPages(9, 8)).toBe(2)
  })

  it('越界的页码退到最后一个有数据的页，至少是第一页', () => {
    expect(clampPage(5, 9, 8)).toBe(2)
    expect(clampPage(2, 9, 8)).toBe(2)
    expect(clampPage(1, 9, 8)).toBe(1)
    expect(clampPage(3, 0, 8)).toBe(1)
  })
})

describe('querySessions', () => {
  const all = Array.from({ length: 20 }, (_, index) =>
    session(String(index), base + (20 - index) * 1000),
  )
  const query = { keyword: '', status: 'all', page: 1, pageSize: 8 } as const

  it('排序后按页切片，total 是过滤后的总数', () => {
    const page = querySessions(all, { ...query, page: 2 })
    expect(page.items.map((item) => item.id)).toEqual(['8', '9', '10', '11', '12', '13', '14', '15'])
    expect(page.total).toBe(20)
    expect(page.page).toBe(2)
  })

  it('最后一页只有剩下的条数', () => {
    const page = querySessions(all, { ...query, page: 3 })
    expect(page.items).toHaveLength(4)
    expect(page.total).toBe(20)
  })

  it('页码越界时本页为空，total 不变', () => {
    const page = querySessions(all, { ...query, page: 9 })
    expect(page.items).toEqual([])
    expect(page.total).toBe(20)
  })

  it('页码小于 1 时按第一页处理', () => {
    expect(querySessions(all, { ...query, page: 0 }).page).toBe(1)
    expect(querySessions(all, { ...query, page: 0 }).items).toHaveLength(8)
  })
})
