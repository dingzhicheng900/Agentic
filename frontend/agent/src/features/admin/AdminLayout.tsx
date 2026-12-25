import { Suspense, useState, type ReactNode } from 'react'
import { Link, NavLink, Outlet, useNavigate } from 'react-router'
import { ArrowLeftIcon, LayoutDashboardIcon, LogOutIcon, MenuIcon, ShieldOffIcon } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogTitle } from '@/components/ui/dialog'
import { cn } from '@/lib/utils'
import { commonCopy } from '@/shared/constants/copy'
import { shellColumnClass, shellRootClass } from '@/shared/constants/layout'
import { useMediaQuery } from '@/shared/hooks/use-media-query'
import { ADMIN_HOME_PATH } from '@/shared/lib/routes'
import { canAccessAdmin, useAuth } from '@/entities/user'
import { adminCopy } from './copy'
import { DashboardSkeleton } from './dashboard/DashboardSkeleton'

/**
 * 管理后台骨架：侧栏（品牌 / 导航 / 返回对话 / 用户）+ 顶栏 + 内容区，版式与主界面 AppShell 一致。
 * 兼做权限守卫：登录态由外层 RequireAuth 保证，这里只判断有没有后台权限，没有就渲染无权限页、
 * 不挂载后台的任何页面。主题切换住在 app/theme，feature 不能反向依赖，由路由层经 themeSlot 注入。
 */
export function AdminLayout({ themeSlot }: { themeSlot?: ReactNode }) {
  const { user } = useAuth()
  const isNarrow = useMediaQuery('(max-width: 1023px)')
  const [drawerOpen, setDrawerOpen] = useState(false)

  if (!user || !canAccessAdmin(user)) return <ForbiddenPage />

  return (
    <div className={shellRootClass}>
      {!isNarrow && <AdminSidebar themeSlot={themeSlot} />}

      <div className={shellColumnClass}>
        {/* 窄屏下抽屉里的每个链接都带 onNavigate：点了就收起抽屉（同 AppShell 的做法） */}
        <header className="flex h-11 shrink-0 items-center gap-2 border-b px-2 md:px-4">
          {isNarrow && (
            <Button
              variant="ghost"
              size="icon-sm"
              className="size-9 shrink-0 pointer-coarse:size-10"
              aria-label={adminCopy.openNav}
              title={adminCopy.openNav}
              onClick={() => setDrawerOpen(true)}
            >
              <MenuIcon aria-hidden />
            </Button>
          )}
          <span className="text-muted-foreground min-w-0 flex-1 truncate text-sm">
            <span className="text-foreground font-serif font-medium">{adminCopy.areaName}</span>
            {' / '}
            {adminCopy.navDashboard}
          </span>
        </header>
        {/* 后台页面整体滚动（不像会话线程那样只滚消息区）。
            必须带 relative：sr-only 一类绝对定位的后代要以 main 为包含块，才会被它的 overflow 裁剪；
            否则它们的包含块是初始包含块，首屏之下有多少隐藏文字就把文档撑多高，整个窗口跟着能滚 */}
        <main className="relative flex min-h-0 min-w-0 flex-1 flex-col overflow-y-auto">
          <Suspense fallback={<DashboardSkeleton />}>
            <Outlet />
          </Suspense>
        </main>
      </div>

      {isNarrow && (
        <Dialog open={drawerOpen} onOpenChange={setDrawerOpen}>
          <DialogContent className="left-0 top-0 h-dvh w-60 max-w-[85vw] translate-x-0 translate-y-0 gap-0 rounded-none border-0 p-0 [&>button]:hidden">
            <DialogTitle className="sr-only">{adminCopy.openNav}</DialogTitle>
            <DialogDescription className="sr-only">{adminCopy.navLabel}</DialogDescription>
            <AdminSidebar themeSlot={themeSlot} onNavigate={() => setDrawerOpen(false)} />
          </DialogContent>
        </Dialog>
      )}
    </div>
  )
}

/** 后台侧栏：品牌行 → 导航 → 底部（主题切换 / 返回对话 / 用户与退出） */
function AdminSidebar({ themeSlot, onNavigate }: { themeSlot?: ReactNode; onNavigate?: () => void }) {
  const { user, logout } = useAuth()

  return (
    <aside className="bg-sidebar text-sidebar-foreground flex w-60 shrink-0 flex-col border-r">
      <div className="flex flex-col px-3 pt-3 pb-2">
        <span className="font-serif text-base font-semibold tracking-tight">{adminCopy.brand}</span>
        <span className="text-muted-foreground text-xs">{adminCopy.areaName}</span>
      </div>

      <nav aria-label={adminCopy.navLabel} className="flex-1 px-2">
        <h2 className="text-muted-foreground px-3 pt-2 pb-1 text-xs tracking-[0.04em]">
          {adminCopy.navGroupOverview}
        </h2>
        {/* 当前项沿用主界面的语言：只留左侧 2px 竖线，不整行铺底色 */}
        <NavLink
          to={ADMIN_HOME_PATH}
          end
          onClick={onNavigate}
          className={({ isActive }) =>
            cn(
              'relative mt-0.5 flex items-center gap-2 rounded-lg px-3 py-2 text-start text-sm outline-none pointer-coarse:min-h-10 focus-visible:ring-2 focus-visible:ring-ring',
              isActive
                ? 'text-foreground font-medium'
                : 'text-sidebar-foreground/80 hover:bg-sidebar-accent/60',
            )
          }
        >
          {({ isActive }) => (
            <>
              {isActive && (
                <span
                  aria-hidden="true"
                  className="bg-foreground absolute inset-y-1.5 start-0 w-0.5 rounded-full"
                />
              )}
              <LayoutDashboardIcon aria-hidden className="size-4 shrink-0" />
              {adminCopy.navDashboard}
            </>
          )}
        </NavLink>
      </nav>

      <div className="flex flex-col gap-2 border-t px-3 py-2">
        {themeSlot}
        <Button variant="outline" asChild className="pointer-coarse:min-h-10">
          <Link to="/" onClick={onNavigate}>
            <ArrowLeftIcon aria-hidden />
            {adminCopy.backToChat}
          </Link>
        </Button>
        <div className="flex items-center justify-between gap-2">
          <span className="truncate text-sm" title={user?.username}>
            {user?.username}
          </span>
          <Button
            variant="ghost"
            size="sm"
            className="h-9 shrink-0 gap-1.5 px-2 pointer-coarse:min-h-10"
            onClick={() => void logout()}
          >
            <LogOutIcon aria-hidden className="size-4" />
            {adminCopy.logout}
          </Button>
        </div>
      </div>
    </aside>
  )
}

/** 无权限页：登录着但没有后台权限时整页显示 */
function ForbiddenPage() {
  const navigate = useNavigate()
  return (
    <div className="bg-background flex min-h-dvh flex-col items-center justify-center gap-4 p-6 text-center">
      <ShieldOffIcon aria-hidden className="text-muted-foreground size-8" />
      <h1 className="font-serif text-xl font-semibold tracking-tight">{adminCopy.forbiddenTitle}</h1>
      <p className="text-muted-foreground max-w-sm text-sm">{adminCopy.forbiddenDescription}</p>
      <Button variant="outline" onClick={() => navigate('/')}>
        {commonCopy.backHome}
      </Button>
    </div>
  )
}
