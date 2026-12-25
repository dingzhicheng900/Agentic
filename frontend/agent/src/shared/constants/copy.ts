/** 与业务无关的通用界面文案；业务文案在各 features 下的 copy.ts */
export const commonCopy = {
  retry: '重试',
  backHome: '返回首页',
  close: '关闭',
  cancel: '取消',
  loading: '正在加载…',
  // 异步数据的兜底失败文案（shared/hooks/use-async-resource）
  loadFailed: '加载失败，请稍后重试',
  // 分页（shared/ui/Pagination）
  paginationLabel: '分页',
  pageNumberLabel: (page: number) => `第 ${page} 页`,
  prevPage: '上一页',
  nextPage: '下一页',
  skippedPages: '省略部分页码',
  pageSummary: (from: number, to: number, total: number) => `第 ${from}–${to} 条，共 ${total} 条`,
  // 布局外壳（app 层与侧栏共用，所以放这里）
  openSidebar: '打开对话列表',
  closeSidebar: '关闭对话列表',
  collapseSidebar: '收起侧栏',
  expandSidebar: '展开侧栏',
  sidebarTitle: '对话列表',
  // 主题切换（app/theme/ThemeSwitch）
  themeLabel: '主题',
  themeLight: '浅色',
  themeDark: '深色',
  themeSystem: '跟随系统',
  // 管理后台入口（会话侧栏的按钮；入口不能 import features/admin，文案放这里共用）
  adminEntry: '管理后台',
}
