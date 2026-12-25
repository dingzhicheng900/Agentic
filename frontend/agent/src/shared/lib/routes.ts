/** 会话页面的前端路由（BrowserRouter）；后端接口路径另见 shared/api/endpoints.ts */
export const sessionUrl = (id: string) => `/sessions/${encodeURIComponent(id)}`

/**
 * 管理后台的首页路由（目前只有仪表盘一页）。
 * 入口按钮在会话侧栏（features/sessions），不能 import features/admin，所以路径常量放在这里共用。
 */
export const ADMIN_HOME_PATH = '/admin'
