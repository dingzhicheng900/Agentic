import { useState, type ReactNode } from 'react'
import { Link } from 'react-router'
import {
  ChevronLeftIcon,
  ChevronRightIcon,
  CircleAlertIcon,
  LayoutDashboardIcon,
  LogOutIcon,
  PlusIcon,
} from 'lucide-react'
import { Button } from '@/components/ui/button'
import { commonCopy } from '@/shared/constants/copy'
import { ADMIN_HOME_PATH } from '@/shared/lib/routes'
import { canAccessAdmin, useAuth } from '@/entities/user'
import { useStartSession } from '@/entities/session'
import { sessionsCopy } from './copy'
import { SearchBox } from './SearchBox'
import { SessionList } from './SessionList'

/**
 * 侧栏：品牌行 → 单一主按钮「新对话」（不与标题并排抢注意力，修 A5）→ 搜索 → 分组列表 → 用户与退出。
 * 底部另有「管理后台」入口：有后台权限才渲染，只跳路由常量（不 import features/admin，见 R1）。
 * 折叠态由 app 层的 shell-store 决定，通过 props 传进来（features 不能反向依赖 app）；
 * footerSlot 同理：主题切换住在 app/theme，由 app 层注入（features 不能 import app）。
 */
export function SessionSidebar({
  collapsed = false,
  onToggleCollapsed,
  footerSlot,
}: {
  collapsed?: boolean
  onToggleCollapsed?: () => void
  footerSlot?: ReactNode
}) {
  const { user, logout } = useAuth()
  const { start, starting, error: startError } = useStartSession()
  const [keyword, setKeyword] = useState('')

  // 侧栏只在登录后渲染（RequireAuth）；这里只为把 user 收窄成非空
  if (!user) return null

  if (collapsed) {
    return (
      <aside className="bg-sidebar text-sidebar-foreground flex w-14 shrink-0 flex-col items-center gap-2 border-r py-3">
        <Button
          variant="ghost"
          size="icon-sm"
          className="size-9 pointer-coarse:size-10"
          aria-label={commonCopy.expandSidebar}
          title={commonCopy.expandSidebar}
          onClick={onToggleCollapsed}
        >
          <ChevronRightIcon aria-hidden />
        </Button>
        <Button
          variant="ghost"
          size="icon-sm"
          className="size-9 pointer-coarse:size-10"
          aria-label={sessionsCopy.newSession}
          title={sessionsCopy.newSession}
          disabled={starting}
          onClick={start}
        >
          <PlusIcon aria-hidden />
        </Button>
        {footerSlot}
        {canAccessAdmin(user) && (
          <Button variant="ghost" size="icon-sm" className="size-9 pointer-coarse:size-10" asChild>
            <Link to={ADMIN_HOME_PATH} aria-label={commonCopy.adminEntry} title={commonCopy.adminEntry}>
              <LayoutDashboardIcon aria-hidden />
            </Link>
          </Button>
        )}
        <Button
          variant="ghost"
          size="icon-sm"
          className="mt-auto size-9 pointer-coarse:size-10"
          aria-label={sessionsCopy.logout}
          title={`${sessionsCopy.logout}（${user.username}）`}
          onClick={logout}
        >
          <LogOutIcon aria-hidden />
        </Button>
      </aside>
    )
  }

  return (
    <aside className="bg-sidebar text-sidebar-foreground flex w-60 shrink-0 flex-col border-r">
      <div className="flex items-center justify-between gap-2 px-3 pt-3 pb-2">
        <span className="font-serif text-base font-semibold tracking-tight">
          {sessionsCopy.brand}
        </span>
        {onToggleCollapsed && (
          <Button
            variant="ghost"
            size="icon-sm"
            className="size-8 pointer-coarse:size-10"
            aria-label={commonCopy.collapseSidebar}
            title={commonCopy.collapseSidebar}
            onClick={onToggleCollapsed}
          >
            <ChevronLeftIcon aria-hidden />
          </Button>
        )}
      </div>

      <div className="px-3 pb-2">
        <Button className="w-full pointer-coarse:min-h-10" onClick={start} disabled={starting}>
          <PlusIcon aria-hidden />
          {starting ? sessionsCopy.starting : sessionsCopy.newSession}
        </Button>
      </div>

      {startError && (
        <p role="alert" className="text-destructive mx-3 mb-2 flex items-start gap-1.5 text-xs">
          <CircleAlertIcon aria-hidden className="mt-px size-3.5 shrink-0" />
          <span className="min-w-0">{startError}</span>
        </p>
      )}

      <SearchBox value={keyword} onChange={setKeyword} />

      <nav aria-label={commonCopy.sidebarTitle} className="flex-1 overflow-y-auto px-2 pb-2">
        <SessionList keyword={keyword} />
      </nav>

      <div className="flex flex-col gap-2 border-t px-3 py-2">
        {footerSlot}
        {canAccessAdmin(user) && (
          <Button variant="outline" asChild className="pointer-coarse:min-h-10">
            <Link to={ADMIN_HOME_PATH}>
              <LayoutDashboardIcon aria-hidden />
              {commonCopy.adminEntry}
            </Link>
          </Button>
        )}
        <div className="flex items-center justify-between gap-2">
          <span className="truncate text-sm" title={user.username}>
            {user.username}
          </span>
          {/* 文字按钮而不是纯图标：触屏上目标更大、含义更明确（修 D6） */}
          <Button
            variant="ghost"
            size="sm"
            className="h-9 shrink-0 gap-1.5 px-2 pointer-coarse:min-h-10"
            onClick={logout}
          >
            <LogOutIcon aria-hidden className="size-4" />
            {sessionsCopy.logout}
          </Button>
        </div>
      </div>
    </aside>
  )
}
