import { createContext, useContext } from 'react'
import type { UserView } from './types'

/**
 * 登录态的 context 放在 entities 而不是 features/auth：
 * 侧栏（features/sessions）等其它 feature 也要读当前用户，跨 feature 共享的领域状态按依赖方向规则下沉到这一层。
 */
export type AuthContextValue = {
  /** null 表示未登录；checking 为 true 时还没问完后端 */
  user: UserView | null
  checking: boolean
  login: (username: string, password: string) => Promise<void>
  register: (username: string, password: string) => Promise<void>
  logout: () => Promise<void>
}

export const AuthContext = createContext<AuthContextValue | null>(null)

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext)
  if (!context) throw new Error('useAuth 必须在 AuthProvider 内使用')
  return context
}
