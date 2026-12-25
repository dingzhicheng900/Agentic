/**
 * 后端接口路径的唯一来源：领域 API（entities 下各领域的 api.ts）与协议适配（adapters）都从这里取，
 * 不在各处拼字符串。前端路由（BrowserRouter）是另一回事，见 shared/lib/routes.ts。
 */

const sessionPath = (id: string) => `/api/sessions/${encodeURIComponent(id)}`

export const endpoints = {
  auth: {
    me: '/api/auth/me',
    login: '/api/auth/login',
    register: '/api/auth/register',
    logout: '/api/auth/logout',
  },
  sessions: '/api/sessions',
  session: sessionPath,
  /** 会话历史消息；流式对话走 agui */
  sessionMessages: (id: string) => `${sessionPath(id)}/messages`,
  /** AG-UI 1.0 的 SSE 端点，需要连基址一起用（见 adapters/runtime） */
  agui: '/api/agui',
}
