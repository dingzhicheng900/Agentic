import { describe, expect, it } from 'vitest'
import { canAccessAdmin } from './permissions'
import type { UserView } from './types'

const user: UserView = { id: 'u-1', username: 'zhangsan' }

describe('canAccessAdmin（占位规则）', () => {
  it('已登录即放行', () => {
    expect(canAccessAdmin(user)).toBe(true)
  })

  it('未登录不放行', () => {
    expect(canAccessAdmin(null)).toBe(false)
  })
})
