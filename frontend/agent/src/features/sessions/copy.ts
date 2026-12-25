import type { SessionGroupKey } from '@/entities/session'

/** 时间分组的中文标题（entities 只给 key，界面文案在这里） */
export const GROUP_LABELS: Record<SessionGroupKey, string> = {
  today: '今天',
  week: '本周',
  earlier: '更早',
}

/** 搜索快捷键提示：Mac 上是 ⌘K，其它平台是 Ctrl K */
export function searchHotkeyHint(): string {
  const isMac =
    typeof navigator !== 'undefined' && /Mac|iPhone|iPad/.test(navigator.userAgent || '')
  return isMac ? '⌘K' : 'Ctrl K'
}

export const sessionsCopy = {
  brand: 'webagent',
  newSession: '新对话',
  starting: '请稍候…',
  searchLabel: '搜索对话',
  searchPlaceholder: '搜索对话…',
  loading: '正在加载对话…',
  empty: '还没有对话。在下方输入你的第一个任务，或点「新对话」开始。',
  noMatch: (keyword: string) => `没有匹配「${keyword}」的对话。换一个关键词试试。`,
  listError: '会话列表加载失败',
  retry: '重试',
  moreActions: '更多操作',
  rename: '重命名',
  remove: '删除',
  renameTitle: '重命名对话',
  renameDescription: '给对话换一个好认的名字。',
  deleteTitle: '删除对话',
  deleteDescription: (title: string) => `将删除「${title}」及其全部消息，无法恢复。`,
  cancel: '取消',
  save: '保存',
  confirmDelete: '删除',
  logout: '退出登录',
  collapseSidebar: '收起侧栏',
  expandSidebar: '展开侧栏',
  openSidebar: '打开对话列表',
  closeSidebar: '关闭对话列表',
  failureFallback: '操作失败，请稍后重试',
}
