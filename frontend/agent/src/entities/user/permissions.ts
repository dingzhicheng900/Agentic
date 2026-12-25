import type { UserView } from './types'

/**
 * 管理后台的访问权限（占位）。后端 UserView 目前只有 id 与 username，没有角色字段，
 * 所以先按「已登录即可进入后台」放行；后端补上角色后只改这一处（例如改成读 user.role）。
 * 侧栏入口与后台骨架都靠它判断：不通过时不渲染入口，直接访问 /admin 显示无权限页。
 * 例：canAccessAdmin(user)  →  已登录为 true，未登录（null）为 false
 */
export function canAccessAdmin(user: UserView | null): boolean {
  return user !== null
}
