import { api } from '@/shared/api/http'
import { endpoints } from '@/shared/api/endpoints'
import type { SessionView } from './types'

/** 会话管理。历史消息在 entities/message，流式对话不在这里，走 AG-UI 的 POST /api/agui */
export const sessionsApi = {
  list: () => api<SessionView[]>(endpoints.sessions),
  /** 不带标题时后端命名为「新会话」 */
  create: (title?: string) =>
    api<SessionView>(endpoints.sessions, {
      method: 'POST',
      body: JSON.stringify(title?.trim() ? { title: title.trim() } : {}),
    }),
  // 无返回体接口解包后是 null（api<void>），调用方都忽略返回值
  rename: (id: string, title: string) =>
    api<void>(endpoints.session(id), { method: 'PATCH', body: JSON.stringify({ title }) }),
  remove: (id: string) => api<void>(endpoints.session(id), { method: 'DELETE' }),
}
