import type { ReactNode } from 'react'
import { AuthProvider } from '@/features/auth'
import { ToastHost } from '@/shared/ui/Toast'
import { ThemeProvider } from './theme/ThemeProvider'

/** Provider 组合顺序的唯一声明处：新增全局 Provider 只改这里 */
export function AppProviders({ children }: { children: ReactNode }) {
  return (
    <ThemeProvider>
      <AuthProvider>{children}</AuthProvider>
      {/* 提示条挂在路由之外：跳去登录页之后「登录已失效」还看得见 */}
      <ToastHost />
    </ThemeProvider>
  )
}
