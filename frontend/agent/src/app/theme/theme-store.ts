import { create } from 'zustand'
import { persist } from 'zustand/middleware'

/** 用户偏好：浅 / 深 / 跟随系统；落地的实际主题由 resolveTheme 给出 */
export type ThemePreference = 'light' | 'dark' | 'system'
export type ResolvedTheme = 'light' | 'dark'

/** localStorage 键名；index.html 的首帧防闪烁脚本读同一个键 */
export const THEME_STORAGE_KEY = 'webagent-theme'

/** 未知取值（localStorage 被改坏）按「跟随系统」处理，与防闪烁脚本的兜底保持一致 */
export function resolveTheme(
  preference: ThemePreference,
  systemPrefersDark: boolean,
): ResolvedTheme {
  if (preference === 'dark') return 'dark'
  if (preference === 'light') return 'light'
  return systemPrefersDark ? 'dark' : 'light'
}

type ThemeState = {
  preference: ThemePreference
  setPreference: (preference: ThemePreference) => void
}

/** 主题偏好只存 localStorage，不同步后端（后端没有设置接口） */
export const useThemeStore = create<ThemeState>()(
  persist(
    (set) => ({
      preference: 'system',
      setPreference: (preference) => set({ preference }),
    }),
    { name: THEME_STORAGE_KEY },
  ),
)
