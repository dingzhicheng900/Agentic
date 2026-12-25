import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

/** 内存版 localStorage：zustand persist 用它读写 */
function memoryStorage() {
  const data = new Map<string, string>()
  return {
    getItem: (key: string) => data.get(key) ?? null,
    setItem: (key: string, value: string) => {
      data.set(key, value)
    },
    removeItem: (key: string) => {
      data.delete(key)
    },
  }
}

/** 重新求值模块：模拟刷新页面，persist 会在创建时从 localStorage 水合 */
async function loadStore() {
  vi.resetModules()
  return import('./theme-store')
}

beforeEach(() => {
  // zustand persist 的默认存储是 window.localStorage（不是裸 localStorage），node 环境里要连 window 一起补
  vi.stubGlobal('window', { localStorage: memoryStorage() })
})

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('resolveTheme', () => {
  it('浅 / 深按偏好原样落地', async () => {
    const { resolveTheme } = await loadStore()
    expect(resolveTheme('light', true)).toBe('light')
    expect(resolveTheme('dark', false)).toBe('dark')
  })

  it('跟随系统时看系统主题', async () => {
    const { resolveTheme } = await loadStore()
    expect(resolveTheme('system', true)).toBe('dark')
    expect(resolveTheme('system', false)).toBe('light')
  })

  it('未知取值按跟随系统兜底（与 index.html 的防闪烁脚本一致）', async () => {
    const { resolveTheme } = await loadStore()
    expect(resolveTheme('blue' as 'light', true)).toBe('dark')
  })
})

describe('useThemeStore', () => {
  it('默认跟随系统', async () => {
    const { useThemeStore } = await loadStore()
    expect(useThemeStore.getState().preference).toBe('system')
  })

  it('切换后写进 localStorage，格式是防闪烁脚本读得到的 { state: { preference } }', async () => {
    const { useThemeStore, THEME_STORAGE_KEY } = await loadStore()
    useThemeStore.getState().setPreference('dark')

    const raw = window.localStorage.getItem(THEME_STORAGE_KEY)
    expect(raw).not.toBeNull()
    expect(JSON.parse(raw!).state.preference).toBe('dark')
  })

  it('刷新后恢复上次的偏好', async () => {
    const first = await loadStore()
    first.useThemeStore.getState().setPreference('light')

    const second = await loadStore()
    expect(second.useThemeStore.getState().preference).toBe('light')
  })
})
