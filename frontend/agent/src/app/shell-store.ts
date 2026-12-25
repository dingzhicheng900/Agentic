import { create } from 'zustand'

const STORAGE_KEY = 'webagent-sidebar-collapsed'

function readCollapsed(): boolean {
  try {
    return localStorage.getItem(STORAGE_KEY) === '1'
  } catch {
    // 隐私模式等场景下 localStorage 不可用，按展开处理
    return false
  }
}

/**
 * 布局外壳状态：宽屏的侧栏折叠、窄屏的抽屉开合。
 * 当前会话 id 不进 store（唯一事实源是 URL）；会话列表在 entities/session/store.ts。
 */
export type ShellState = {
  /** ≥1024px：侧栏收成 56px 图标条；偏好存 localStorage */
  collapsed: boolean
  /** <1024px：侧栏以抽屉形式开合 */
  drawerOpen: boolean
  toggleCollapsed: () => void
  setDrawerOpen: (open: boolean) => void
}

export const useShellStore = create<ShellState>()((set, get) => ({
  collapsed: readCollapsed(),
  drawerOpen: false,

  toggleCollapsed: () => {
    const collapsed = !get().collapsed
    try {
      localStorage.setItem(STORAGE_KEY, collapsed ? '1' : '0')
    } catch {
      // 存不下就算了，本次会话内仍然生效
    }
    set({ collapsed })
  },

  setDrawerOpen: (drawerOpen) => set({ drawerOpen }),
}))
