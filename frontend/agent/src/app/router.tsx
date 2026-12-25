import { lazy, Suspense } from 'react'
import { Navigate, Route, Routes } from 'react-router'
import { LoginPage, RequireAuth } from '@/features/auth'
import { HomePage } from '@/features/home'
import { ADMIN_HOME_PATH } from '@/shared/lib/routes'
import { AdminSkeleton } from './AdminSkeleton'
import { AppShell } from './AppShell'
import { AppSkeleton } from './AppSkeleton'
import { ThemeSwitch } from './theme/ThemeSwitch'

// 会话线程带着 assistant-ui / AG-UI / Markdown 整套依赖，按路由懒加载：登录页和首页空态不用下载它们。
// 全部 lazy 声明集中在本文件；不新增 vite.config.ts 的 codeSplitting.groups（手工分包会造成 chunk 循环 import）
const SessionThread = lazy(() =>
  import('@/features/thread').then((module) => ({ default: module.SessionThread })),
)
// 管理后台同理，整体进独立 chunk。侧栏入口按钮只引用路由常量、不 import features/admin，
// 否则后台会被静态拉进主界面的入口 chunk
const AdminLayout = lazy(() =>
  import('@/features/admin').then((module) => ({ default: module.AdminLayout })),
)
const DashboardPage = lazy(() =>
  import('@/features/admin').then((module) => ({ default: module.DashboardPage })),
)

/** /login 公开；其余页面都要登录，外面套主界面骨架（会话列表状态在 AppShell 里装载）；/admin 走后台骨架 */
export function AppRouter() {
  return (
    <Routes>
      <Route path="/login" element={<LoginPage themeSlot={<ThemeSwitch />} />} />
      <Route
        element={
          <RequireAuth>
            <AppShell />
          </RequireAuth>
        }
      >
        <Route index element={<HomePage />} />
        <Route
          path="sessions/:sessionId"
          element={
            <Suspense fallback={<AppSkeleton />}>
              <SessionThread />
            </Suspense>
          }
        />
      </Route>
      <Route
        path="admin"
        element={
          <RequireAuth>
            <Suspense fallback={<AdminSkeleton />}>
              <AdminLayout themeSlot={<ThemeSwitch />} />
            </Suspense>
          </RequireAuth>
        }
      >
        <Route index element={<DashboardPage />} />
        <Route path="*" element={<Navigate to={ADMIN_HOME_PATH} replace />} />
      </Route>
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  )
}
