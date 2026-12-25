import { describe, expect, it } from 'vitest'
import { filterSessionsByTitle, groupSessionsByTime } from './model'
import type { SessionView } from './types'

// 2026-12-09 15:30 是周三；本周一是 2026-12-07
const now = new Date(2026, 11, 9, 15, 30).getTime()
const session = (id: string, updatedAt: number, title = `会话 ${id}`): SessionView => ({
  id,
  title,
  updatedAt,
})

describe('groupSessionsByTime', () => {
  it('按今天 / 本周 / 更早分组，空组不产出', () => {
    const groups = groupSessionsByTime(
      [
        session('a', new Date(2026, 11, 9, 8).getTime()),
        session('b', new Date(2026, 11, 8, 20).getTime()),
        session('c', new Date(2026, 11, 1).getTime()),
      ],
      now,
    )

    expect(groups.map((group) => group.key)).toEqual(['today', 'week', 'earlier'])
    expect(groups[0].sessions.map((item) => item.id)).toEqual(['a'])
    expect(groups[1].sessions.map((item) => item.id)).toEqual(['b'])
    expect(groups[2].sessions.map((item) => item.id)).toEqual(['c'])
  })

  it('本周一 00:00 是本周的下界，周日归到更早', () => {
    const groups = groupSessionsByTime(
      [
        session('monday', new Date(2026, 11, 7).getTime()),
        session('sunday', new Date(2026, 11, 6, 23, 59).getTime()),
      ],
      now,
    )

    expect(groups.map((group) => group.key)).toEqual(['week', 'earlier'])
    expect(groups[0].sessions[0].id).toBe('monday')
    expect(groups[1].sessions[0].id).toBe('sunday')
  })

  it('今天 00:00 是今天的下界，昨天 23:59 归本周', () => {
    const groups = groupSessionsByTime(
      [
        session('todayStart', new Date(2026, 11, 9).getTime()),
        session('lastNight', new Date(2026, 11, 8, 23, 59).getTime()),
      ],
      now,
    )

    expect(groups.map((group) => group.key)).toEqual(['today', 'week'])
  })

  it('组内保持入参顺序（后端已按 updatedAt 倒序），不按 id 排', () => {
    const groups = groupSessionsByTime(
      [
        session('z', new Date(2026, 11, 9, 10).getTime()),
        session('a', new Date(2026, 11, 9, 9).getTime()),
      ],
      now,
    )

    expect(groups[0].sessions.map((item) => item.id)).toEqual(['z', 'a'])
  })

  it('空列表不产出任何分组', () => {
    expect(groupSessionsByTime([], now)).toEqual([])
  })
})

describe('filterSessionsByTitle', () => {
  const sessions = [session('a', now, '周报结构梳理'), session('b', now, 'README 讲解')]

  it('关键词为空或全空白时返回全部', () => {
    expect(filterSessionsByTitle(sessions, '')).toHaveLength(2)
    expect(filterSessionsByTitle(sessions, '   ')).toHaveLength(2)
  })

  it('按标题子串过滤，大小写不敏感', () => {
    expect(filterSessionsByTitle(sessions, '周报').map((item) => item.id)).toEqual(['a'])
    expect(filterSessionsByTitle(sessions, 'readme').map((item) => item.id)).toEqual(['b'])
  })

  it('没有命中时返回空数组', () => {
    expect(filterSessionsByTitle(sessions, '不存在的关键词')).toEqual([])
  })
})
