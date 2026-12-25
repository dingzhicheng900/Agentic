import { useEffect } from 'react'
import { Outlet, useLocation } from 'react-router'
import { Dialog, DialogContent, DialogDescription, DialogTitle } from '@/components/ui/dialog'
import { commonCopy } from '@/shared/constants/copy'
import { shellColumnClass, shellMainClass, shellRootClass } from '@/shared/constants/layout'
import { useMediaQuery } from '@/shared/hooks/use-media-query'
import { useSessionStore } from '@/entities/session'
import { SessionSidebar } from '@/features/sessions'
import { AppTopBar } from './AppTopBar'
import { useShellStore } from './shell-store'
import { ThemeSwitch } from './theme/ThemeSwitch'

/**
 * 主界面骨架：宽屏是「侧栏 + 顶栏 + 主区」，窄屏（<1024px）侧栏换成抽屉，
 * 抽屉复用 registry 的 radix Dialog（焦点陷阱、Escape 关闭、滚动锁定都是现成的）。
 */
export function AppShell() {
  const isNarrow = useMediaQuery('(max-width: 1023px)')
  const drawerOpen = useShellStore((state) => state.drawerOpen)
  const setDrawerOpen = useShellStore((state) => state.setDrawerOpen)
  const collapsed = useShellStore((state) => state.collapsed)
  const toggleCollapsed = useShellStore((state) => state.toggleCollapsed)
  const location = useLocation()

  // 进入主界面拉一次对话列表；离开（登出、401 跳登录页）时清空，
  // 等价于旧的 SessionsProvider 挂载/卸载：不会把上一个用户的列表带到下一次登录
  useEffect(() => {
    void useSessionStore.getState().refresh()
    return () => useSessionStore.getState().reset()
  }, [])

  // 窄屏下切换路由（含删除当前对话回首页）就收起抽屉
  useEffect(() => {
    setDrawerOpen(false)
  }, [location.pathname, setDrawerOpen])

  return (
    // 高度链收口：外层 overflow-hidden + 中间两层 min-h-0，让 registry 的 ThreadPrimitive.Viewport
    // 成为唯一滚动容器。column flex 子项默认 min-height: auto，长消息会把 main 顶出 h-dvh 盒子，
    // 退化成整页滚动、composer 被推出首屏（交接书 §3.4）。
    <div className={shellRootClass}>
      {!isNarrow && (
        <SessionSidebar
          collapsed={collapsed}
          onToggleCollapsed={toggleCollapsed}
          footerSlot={<ThemeSwitch compact={collapsed} />}
        />
      )}

      <div className={shellColumnClass}>
        {isNarrow && <AppTopBar onOpenSidebar={() => setDrawerOpen(true)} />}
        <main className={shellMainClass}>
          <Outlet />
        </main>
      </div>

      {isNarrow && (
        <Dialog open={drawerOpen} onOpenChange={setDrawerOpen}>
          <DialogContent className="left-0 top-0 h-dvh w-60 max-w-[85vw] translate-x-0 translate-y-0 gap-0 rounded-none border-0 p-0 [&>button]:hidden">
            <DialogTitle className="sr-only">{commonCopy.sidebarTitle}</DialogTitle>
            <DialogDescription className="sr-only">{commonCopy.openSidebar}</DialogDescription>
            <SessionSidebar footerSlot={<ThemeSwitch />} />
          </DialogContent>
        </Dialog>
      )}
    </div>
  )
}
