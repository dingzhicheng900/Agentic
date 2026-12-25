import { api } from '@/shared/api/http'
import { endpoints } from '@/shared/api/endpoints'
import type { MessageView } from './types'

/** 会话历史消息。工具调用没有落库，历史里只剩正文和思考 */
export const messagesApi = {
  history: (id: string) => api<MessageView[]>(endpoints.sessionMessages(id)),
}
