import { api } from '@/shared/api/http'
import { endpoints } from '@/shared/api/endpoints'
import type { UserView } from './types'

/** 认证接口。token 只在 HttpOnly Cookie 里，响应体只含用户信息 */
export const authApi = {
  me: () => api<UserView>(endpoints.auth.me),
  login: (username: string, password: string) =>
    api<UserView>(endpoints.auth.login, { method: 'POST', body: JSON.stringify({ username, password }) }),
  /** 注册即登录 */
  register: (username: string, password: string) =>
    api<UserView>(endpoints.auth.register, { method: 'POST', body: JSON.stringify({ username, password }) }),
  // 无返回体接口解包后是 null
  logout: () => api<void>(endpoints.auth.logout, { method: 'POST' }),
}
