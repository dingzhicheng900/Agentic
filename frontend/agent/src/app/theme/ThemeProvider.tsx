import { useEffect, type ReactNode } from 'react'
import { resolveTheme, useThemeStore } from './theme-store'

const DARK_QUERY = '(prefers-color-scheme: dark)'

/**
 * 把主题偏好落到 <html> 的 dark 类上。
 * 首帧由 index.html 的同步脚本按同一套规则算好，这里只负责之后的切换，以及「跟随系统」时系统主题的变化。
 */
export function ThemeProvider({ children }: { children: ReactNode }) {
  const preference = useThemeStore((state) => state.preference)

  useEffect(() => {
    const media = window.matchMedia(DARK_QUERY)
    const apply = () => {
      const dark = resolveTheme(preference, media.matches) === 'dark'
      document.documentElement.classList.toggle('dark', dark)
    }
    apply()
    media.addEventListener('change', apply)
    return () => media.removeEventListener('change', apply)
  }, [preference])

  return children
}
