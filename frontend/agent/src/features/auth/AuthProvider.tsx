import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react'
import { authApi, AuthContext, type AuthContextValue, type UserView } from '@/entities/user'
import { onUnauthorized } from '@/shared/api/http'
import { pushToast } from '@/shared/ui/toast-store'
import { authCopy } from './copy'

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<UserView | null>(null)
  const [checking, setChecking] = useState(true)
  // 401 时要不要提示「登录已失效」：只有本来就登录着才算失效，
  // 启动时那次 /api/auth/me 的 401 是「未登录」的正常探测，不该弹提示
  const loggedIn = useRef(false)

  useEffect(() => {
    loggedIn.current = user !== null
  }, [user])

  // token 在 HttpOnly Cookie 里，前端读不到，启动时问一次后端当前是谁。
  // 未登录和后端不可达都按未登录处理，后者的报错会在登录页提交时展示
  useEffect(() => {
    let cancelled = false
    authApi.me()
      .then((me) => {
        if (!cancelled) setUser(me)
      })
      .catch(() => undefined)
      .finally(() => {
        if (!cancelled) setChecking(false)
      })
    return () => {
      cancelled = true
    }
  }, [])

  // 任意请求 401（比如服务重启后会话失效）→ 登录态作废 + 提示一次，RequireAuth 随即送去 /login
  useEffect(
    () =>
      onUnauthorized(() => {
        if (loggedIn.current) pushToast(authCopy.loginExpired, 'error')
        loggedIn.current = false
        setUser(null)
      }),
    [],
  )

  const login = useCallback(async (username: string, password: string) => {
    setUser(await authApi.login(username, password))
  }, [])

  const register = useCallback(async (username: string, password: string) => {
    setUser(await authApi.register(username, password))
  }, [])

  const logout = useCallback(async () => {
    // 登出接口失败（比如后端已重启）也不影响前端清掉登录态
    await authApi.logout().catch(() => undefined)
    setUser(null)
  }, [])

  const value: AuthContextValue = { user, checking, login, register, logout }

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}
