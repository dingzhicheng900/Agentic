import type { ReactNode } from 'react'
import { Navigate, useLocation } from 'react-router'
import { useAuth } from '@/entities/user'

/** 受保护内容：登录态确认完之前显示占位，未登录跳登录页并记住原路径 */
export function RequireAuth({ children }: { children: ReactNode }) {
  const { user, checking } = useAuth()
  const location = useLocation()

  if (checking) {
    return (
      <div className="bg-background text-muted-foreground flex h-dvh items-center justify-center text-sm">
        正在确认登录态…
      </div>
    )
  }
  if (!user) {
    return <Navigate to="/login" replace state={{ from: location.pathname }} />
  }
  return children
}
