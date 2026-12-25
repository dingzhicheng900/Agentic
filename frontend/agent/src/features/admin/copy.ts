/**
 * 管理后台的界面文案集中处：组件里不再散落字面量。
 * 带参数的键是函数，拼接处只在这里出现。侧栏入口按钮的文案在 shared/constants/copy.ts（会话侧栏也要用）。
 * 只保留真正被引用的键：加载失败的文案来自接口抛出的错误，不在这里重复定义。
 */

export const adminCopy = {
  // —— 骨架 ——
  brand: 'webagent',
  areaName: '管理后台',
  navLabel: '后台导航',
  navGroupOverview: '概览',
  navDashboard: '仪表盘',
  openNav: '打开后台导航',
  backToChat: '返回对话',
  logout: '退出登录',

  // —— 无权限 ——
  forbiddenTitle: '没有管理权限',
  forbiddenDescription: '当前账号不能访问管理后台。如需开通，请联系管理员。',

  // —— 页头 ——
  dashboardTitle: '仪表盘',
  dashboardDescription: '用户、对话与工具调用的整体情况',
  demoBadge: '演示数据 · 未对接后端',
  loading: '正在加载…',

  // —— 时间范围 ——
  rangeLabel: '时间范围',
  range7d: '近 7 天',
  range14d: '近 14 天',
  range30d: '近 30 天',
  rangeCustom: '自定义',
  customRangeTitle: '自定义时间范围',
  customStart: '开始日期',
  customEnd: '结束日期',
  customApply: '应用',
  customReset: '清除',
  customStartRequired: '请选择开始日期',
  customEndRequired: '请选择结束日期',
  customDateInvalid: '日期格式不对',
  customStartTooEarly: (date: string) => `最早只能选到 ${date}`,
  customEndAfterToday: '结束日期不能晚于今天',
  customEndBeforeStart: '结束日期不能早于开始日期',
  customSpanTooLong: (maxDays: number) => `跨度不能超过 ${maxDays} 天`,

  // —— 指标卡 ——
  kpiSessions: '对话数',
  kpiMessages: '消息数',
  kpiActiveUsers: '活跃用户',
  kpiToolCalls: '工具调用',
  kpiSessionsHint: '所选时间范围内新发起的对话数',
  kpiMessagesHint: '所选时间范围内产生的消息数',
  kpiActiveUsersHint: '所选时间范围内发起过对话的用户数',
  kpiToolCallsHint: '所选时间范围内 agent 调用工具的次数',
  compareLabel: '较上一周期',
  changeFlat: '与上一周期持平',
  noBaseline: '上一周期没有数据，无法比较',

  // —— 趋势图 ——
  trendTitle: '对话与消息趋势',
  trendDescription: '柱是每天发起的对话，线是每天产生的消息',
  trendEmpty: '所选时间范围内没有数据',
  trendEmptyHint: (days: number) => `演示数据只覆盖最近 ${days} 天，换一个更近的时间范围试试`,
  legendSessions: '对话',
  legendMessages: '消息',
  colDate: '日期',
  today: '今天',
  chartLabel: '对话与消息趋势图，左右方向键可以逐日查看',

  // —— 工具调用排行 ——
  toolRankTitle: '工具调用排行',
  toolRankDescription: '所选时间范围内调用最多的工具',
  toolRankEmpty: '所选时间范围内没有工具调用',
  toolRankUnit: (count: number) => `${count} 次`,

  // —— 最近会话 ——
  sessionsTitle: '最近会话',
  sessionsDescription: '可以搜索、按状态筛选，并批量删除已结束的会话',
  searchLabel: '搜索最近会话',
  searchPlaceholder: '搜索标题或用户名…',
  statusFilterLabel: '按状态筛选',
  statusAll: '全部状态',
  statusRunning: '进行中',
  statusCompleted: '已完成',
  colTitle: '标题',
  colUser: '用户',
  colStatus: '状态',
  colMessages: '消息',
  colToolCalls: '工具调用',
  colLastActive: '最后活跃',
  colActions: '操作',
  selectPage: '选择本页全部可删除的会话',
  selectRow: (title: string) => `选择「${title}」`,
  runningProtected: '进行中的会话不能删除',
  deleteRow: (title: string) => `删除「${title}」`,
  selectedCount: (count: number) => `已选 ${count} 项`,
  batchDelete: (count: number) => `删除 ${count} 个会话`,
  clearSelection: '取消选择',
  deleteOneTitle: '删除会话',
  deleteOneDescription: (title: string) => `将删除「${title}」及其全部消息，无法恢复。`,
  deleteManyTitle: '批量删除会话',
  deleteManyDescription: (count: number) => `将删除选中的 ${count} 个会话及其全部消息，无法恢复。`,
  confirmDelete: '删除',
  deleteDone: (count: number) => `已删除 ${count} 个会话`,
  deleteFailed: '删除失败，请稍后重试',
  emptySessions: '还没有会话',
  emptySessionsHint: '用户发起对话后，会出现在这里',
  emptySearch: (keyword: string) => `没有匹配「${keyword}」的会话`,
  emptyStatus: (status: string) => `没有「${status}」的会话`,
  emptyFilterHint: '换一个关键词或状态试试',
  clearFilters: '清除筛选',

  // —— 最近注册用户 ——
  usersTitle: '最近注册用户',
  usersEmpty: '还没有注册用户',
  roleAdmin: '管理员',
  roleMember: '普通用户',

  // —— 服务状态 ——
  serviceTitle: '服务状态',
  serviceDescription: '各依赖服务的运行情况',
  serviceEmpty: '没有要监控的服务',
  serviceOk: '正常',
  serviceOff: '未启用',

  // —— 模拟接口 ——
  mockFailure: '模拟请求失败，请重试',
}
