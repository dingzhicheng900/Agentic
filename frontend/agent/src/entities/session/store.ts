import { create } from 'zustand'
import { ApiError } from '@/shared/api/http'
import { sessionsApi } from './api'
import type { SessionView } from './types'

/** 会话标题未被改过时后端命名为「新会话」，首条发言会把它改成内容截断 */
export const EMPTY_SESSION_TITLE = '新会话'

/** 会话列表的唯一状态源：列表 + 加载态 + CRUD 动作。当前会话 id 不进 store，事实在 URL 上 */
export type SessionState = {
  sessions: SessionView[]
  loading: boolean
  /** 列表加载失败的文案；成功后清空 */
  error: string | null
  /** 拉取会话列表；并发的调用合并成一次请求 */
  refresh: () => Promise<void>
  /** 新建会话；已有空会话时直接复用，连点也只建一个 */
  create: (title?: string) => Promise<SessionView>
  rename: (id: string, title: string) => Promise<void>
  remove: (id: string) => Promise<void>
  /** 回到初始状态；登出、401 跳登录页时由 AppShell 卸载时调用（等价于旧 SessionsProvider 卸载） */
  reset: () => void
}

// 进行中的请求：并发触发时合并成一次，避免重复请求或连点时建出多个会话。
// 放模块级而不是 useRef：store 不随组件生命周期重建，action 身份天然稳定
let refreshing: Promise<void> | null = null
let creating: Promise<SessionView> | null = null
// reset 之后才回来的响应不再写状态，等价于旧 Provider 卸载后 setState 被丢弃
let generation = 0

export const useSessionStore = create<SessionState>()((set, get) => ({
  sessions: [],
  loading: true,
  error: null,

  refresh: () => {
    if (refreshing) return refreshing
    const startedAt = generation
    const task: Promise<void> = sessionsApi
      .list()
      .then((list) => {
        if (startedAt !== generation) return
        set({ sessions: list, error: null })
      })
      .catch((e: unknown) => {
        if (startedAt !== generation) return
        set({ error: e instanceof ApiError ? e.message : '会话列表加载失败' })
      })
      .finally(() => {
        if (refreshing === task) refreshing = null
        if (startedAt === generation) set({ loading: false })
      })
    refreshing = task
    return task
  },

  create: (title?: string) => {
    if (creating) return creating
    const startedAt = generation
    const task: Promise<SessionView> = (async () => {
      // 冷启动时 AppShell 的首载 refresh 可能还没回来，直接读 sessions 会让复用判定必然失效、
      // 真建出一条重复空会话（评审 P1-2）。refresh 自带并发合并，这里 await 不会多发请求
      if (get().loading) await get().refresh()
      // 已有还没发过言的会话就复用它，避免连点「新建」堆积一串空会话
      const empty = get().sessions.find((session) => session.title === EMPTY_SESSION_TITLE)
      if (empty) return empty
      const created = await sessionsApi.create(title)
      // 链式 refresh：入口代次若已被 reset（登出 / 401） supersede，响应属于上一代，不写状态（评审 P1-1）
      if (startedAt === generation) await get().refresh()
      return created
    })().finally(() => {
      if (creating === task) creating = null
    })
    creating = task
    return task
  },

  rename: async (id, title) => {
    const startedAt = generation
    await sessionsApi.rename(id, title)
    if (startedAt !== generation) return
    await get().refresh()
  },

  remove: async (id) => {
    const startedAt = generation
    await sessionsApi.remove(id)
    if (startedAt !== generation) return
    await get().refresh()
  },

  reset: () => {
    generation += 1
    refreshing = null
    creating = null
    set({ sessions: [], loading: true, error: null })
  },
}))
