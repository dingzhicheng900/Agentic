import { startOfLocalDay } from '@/shared/lib/format'
import { addDays, daysBetween, previousRange, toDateInput, DAY_MS } from './range'
import type {
  AdminRole,
  AdminSession,
  AdminSessionStatus,
  AdminUser,
  DateRange,
  DayPoint,
  ServiceState,
  ToolUsage,
  TrendOverview,
  TrendTotals,
} from './types'

/**
 * 演示数据：全部由种子确定地生成，刷新后不变；时间锚在传入的 now（毫秒），所以日期永远贴近「今天」。
 * 这里没有任何网络请求，接入后端后整个文件可以删掉。
 */

/** 数据起点：今天往前这么多天（含今天）有数据，更早的日期是空的 */
export const DATA_DAYS = 60
export const USER_COUNT = 120
export const SESSION_COUNT = 46
/** 进行中的会话数：它们最近还在活动，且不能被删除 */
const RUNNING_SESSION_COUNT = 3

type Random = () => number

/** FNV-1a：把一段文字变成 32 位种子，同一段文字每次得到同一个值 */
function hash(text: string): number {
  let value = 0x811c9dc5
  for (let i = 0; i < text.length; i++) {
    value ^= text.charCodeAt(i)
    value = Math.imul(value, 0x01000193)
  }
  return value >>> 0
}

/** mulberry32：给定种子后每次调用得到 [0, 1) 上确定的伪随机数 */
function seeded(seed: number): Random {
  let state = seed
  return () => {
    state = (state + 0x6d2b79f5) | 0
    let t = Math.imul(state ^ (state >>> 15), 1 | state)
    t ^= t + Math.imul(t ^ (t >>> 7), 61 | t)
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
}

/** 形如 uuid v4 的 id：只求形状对且确定，不做真正的随机 */
function uuid(random: Random): string {
  const chars = Array.from({ length: 32 }, () => Math.floor(random() * 16).toString(16)).join('')
  return `${chars.slice(0, 8)}-${chars.slice(8, 12)}-4${chars.slice(13, 16)}-8${chars.slice(17, 20)}-${chars.slice(20, 32)}`
}

/** 姓与名的 [汉字, 拼音]；姓的拼音互不相同，拼出来的用户名不会重复 */
const SURNAMES = [
  ['张', 'zhang'],
  ['李', 'li'],
  ['王', 'wang'],
  ['刘', 'liu'],
  ['陈', 'chen'],
  ['杨', 'yang'],
  ['赵', 'zhao'],
  ['黄', 'huang'],
  ['周', 'zhou'],
  ['吴', 'wu'],
  ['徐', 'xu'],
  ['孙', 'sun'],
  ['胡', 'hu'],
  ['朱', 'zhu'],
  ['高', 'gao'],
  ['林', 'lin'],
  ['何', 'he'],
  ['郭', 'guo'],
  ['马', 'ma'],
  ['罗', 'luo'],
] as const

const GIVEN_NAMES = [
  ['伟', 'wei'],
  ['芳', 'fang'],
  ['娜', 'na'],
  ['敏', 'min'],
  ['静', 'jing'],
  ['磊', 'lei'],
  ['军', 'jun'],
  ['洋', 'yang'],
  ['勇', 'yong'],
  ['艳', 'yan'],
  ['杰', 'jie'],
  ['涛', 'tao'],
  ['明', 'ming'],
  ['超', 'chao'],
  ['秀英', 'xiuying'],
  ['霞', 'xia'],
  ['平', 'ping'],
  ['刚', 'gang'],
  ['桂英', 'guiying'],
  ['欣怡', 'xinyi'],
  ['子轩', 'zixuan'],
  ['雨桐', 'yutong'],
  ['浩然', 'haoran'],
  ['思远', 'siyuan'],
  ['晓萌', 'xiaomeng'],
  ['一鸣', 'yiming'],
  ['嘉怡', 'jiayi'],
  ['梓涵', 'zihan'],
  ['宇航', 'yuhang'],
  ['若曦', 'ruoxi'],
] as const

/** 生成 USER_COUNT 个用户：注册时间均匀分布在最近 DATA_DAYS 天内，每 12 个里有 1 个管理员 */
export function buildUsers(now: number): AdminUser[] {
  const random = seeded(hash('webagent-admin-users'))
  const combos = SURNAMES.flatMap(([surname, surnamePinyin]) =>
    GIVEN_NAMES.map(([given, givenPinyin]) => ({ surname, surnamePinyin, given, givenPinyin })),
  )
  // 洗牌后取前 USER_COUNT 个：用户名不重复，且每次洗出的结果相同
  for (let i = combos.length - 1; i > 0; i--) {
    const j = Math.floor(random() * (i + 1))
    const current = combos[i]
    combos[i] = combos[j]
    combos[j] = current
  }

  return combos.slice(0, USER_COUNT).map((combo, index) => {
    const username = `${combo.surnamePinyin}${combo.givenPinyin}`
    const role: AdminRole = index % 12 === 0 ? 'admin' : 'member'
    return {
      id: uuid(random),
      username,
      displayName: `${combo.surname}${combo.given}`,
      email: `${username}@example.com`,
      role,
      createdAt: Math.floor(now - random() * DATA_DAYS * DAY_MS),
    }
  })
}

const SESSION_TITLES = [
  '周报结构梳理',
  'README 阅读与启动步骤',
  '季度报告大纲',
  '会议室预订流程梳理',
  '正则表达式调试',
  '把产品说明翻译成英文',
  '会议纪要整理',
  '调研 AgentScope 的记忆机制',
  '客户反馈分类',
  'Excel 公式求助',
  '竞品功能对比',
  '年会流程策划',
  '简历润色',
  '代码评审意见回复',
  '周会议程准备',
  '技术方案评审记录',
  '差旅报销流程咨询',
  '数据清洗脚本',
  '用户访谈提纲',
  '新人入职指引',
  '接口文档补全',
  'bug 复现步骤整理',
  '英文邮件润色',
  '项目风险清单',
  '采购比价表',
  '培训课件大纲',
  '需求评审问题清单',
  '上线检查清单',
  '季度 OKR 草稿',
  '值班表排班',
  '数据库慢查询分析',
  '前端组件命名讨论',
] as const

/** 生成 SESSION_COUNT 条会话，前 RUNNING_SESSION_COUNT 条进行中 */
export function buildSessions(now: number): AdminSession[] {
  const users = buildUsers(now)
  const random = seeded(hash('webagent-admin-sessions'))
  return Array.from({ length: SESSION_COUNT }, (_, index): AdminSession => {
    const owner = users[Math.floor(random() * users.length)]
    const status: AdminSessionStatus = index < RUNNING_SESSION_COUNT ? 'running' : 'completed'
    const messageCount = 2 + Math.floor(random() * 58)
    // 进行中的会话最近还在活动；已结束的散落在最近 7 天
    const idleMs = status === 'running' ? random() * 20 * 60_000 : random() * 7 * DAY_MS
    return {
      id: uuid(random),
      title: SESSION_TITLES[Math.floor(random() * SESSION_TITLES.length)],
      username: owner.username,
      status,
      messageCount,
      toolCallCount: Math.floor(random() * messageCount * 0.8),
      lastActiveAt: Math.floor(now - idleMs),
    }
  })
}

/** 工具的名称、中文名与基准权重；名称取自 adapters/agui/tool-catalog.ts 里登记过的工具 */
const TOOLS = [
  { name: 'execute', label: '执行命令', weight: 26 },
  { name: 'read_file', label: '读取文件', weight: 18 },
  { name: 'write_file', label: '写入文件', weight: 9 },
  { name: 'edit_file', label: '修改文件', weight: 8 },
  { name: 'web_search', label: '网络搜索', weight: 12 },
  { name: 'grep_files', label: '搜索关键字', weight: 6 },
  { name: 'list_files', label: '列出目录', weight: 5 },
  { name: 'glob_files', label: '匹配文件路径', weight: 3 },
  { name: 'todo_write', label: '更新待办', weight: 4 },
  { name: 'ask_user', label: '向用户提问', weight: 3 },
  { name: 'render_a2ui', label: '生成界面', weight: 2 },
  { name: 'query_meeting_rooms', label: '查询会议室', weight: 2 },
  { name: 'book_meeting_room', label: '预订会议室', weight: 1.5 },
  { name: 'agent_spawn', label: '派发子任务', weight: 0.5 },
] as const

const TOTAL_WEIGHT = TOOLS.reduce((sum, tool) => sum + tool.weight, 0)

const TOOL_LABELS: Record<string, string> = Object.fromEntries(
  TOOLS.map((tool) => [tool.name, tool.label]),
)

/**
 * 把调用总数分到各工具上：按权重加一点随机扰动取配额，再用「最大余数法」补齐取整误差，
 * 保证合计正好等于 total。
 * 例：splitToolCalls(7, random)  →  { execute: 3, read_file: 2, web_search: 2 }
 */
export function splitToolCalls(total: number, random: Random): Record<string, number> {
  const quotas = TOOLS.map(
    (tool) => (total * tool.weight * (0.6 + random() * 0.8)) / TOTAL_WEIGHT,
  )
  const counts = quotas.map((quota) => Math.floor(quota))
  const byRemainder = quotas
    .map((quota, index) => ({ index, remainder: quota - Math.floor(quota) }))
    .sort((a, b) => b.remainder - a.remainder)
  const shortfall = total - counts.reduce((sum, count) => sum + count, 0)
  for (let i = 0; i < shortfall; i++) {
    counts[byRemainder[i % byRemainder.length].index] += 1
  }

  const result: Record<string, number> = {}
  TOOLS.forEach((tool, index) => {
    if (counts[index] > 0) result[tool.name] = counts[index]
  })
  return result
}

/**
 * 某一天的用量；超出数据起点或晚于今天时返回 null。
 * 工作日与周末的基数不同；今天还没过完，按已过的时间比例折算。
 */
export function buildDayPoint(day: number, now: number): DayPoint | null {
  const age = daysBetween(day, startOfLocalDay(now)) - 1
  if (age < 0 || age >= DATA_DAYS) return null

  const random = seeded(hash(`day:${toDateInput(day)}`))
  const weekday = new Date(day).getDay()
  const weekend = weekday === 0 || weekday === 6
  const sessions = Math.max(1, Math.round((weekend ? 14 : 38) * (0.75 + random() * 0.5)))
  const messages = Math.round(sessions * (3 + random() * 5))
  const activeUsers = Math.max(1, Math.round(sessions * (0.5 + random() * 0.25)))
  const toolCalls = Math.round(messages * (0.3 + random() * 0.45))
  if (age > 0) {
    return { day, sessions, messages, activeUsers, toolCalls, tools: splitToolCalls(toolCalls, random) }
  }

  const progress = Math.min(1, Math.max(0.05, (now - day) / DAY_MS))
  const todayToolCalls = Math.round(toolCalls * progress)
  return {
    day,
    sessions: Math.max(1, Math.round(sessions * progress)),
    messages: Math.round(messages * progress),
    activeUsers: Math.max(1, Math.round(activeUsers * progress)),
    toolCalls: todayToolCalls,
    tools: splitToolCalls(todayToolCalls, random),
  }
}

/** 范围内每一天的用量（跳过没有数据的日子） */
export function pointsOf(range: DateRange, now: number): DayPoint[] {
  const points: DayPoint[] = []
  for (let day = range.start; day <= range.end; day = addDays(day, 1)) {
    const point = buildDayPoint(day, now)
    if (point) points.push(point)
  }
  return points
}

/**
 * 把若干天合计成一个周期。活跃用户是去重指标，不能把每天的人数直接相加：
 * 先按天数开方折算一个并集规模，再保证不小于任何一天的人数，并封顶在用户总数。
 */
export function sumPoints(points: readonly DayPoint[]): TrendTotals {
  const sum = (pick: (point: DayPoint) => number) =>
    points.reduce((total, point) => total + pick(point), 0)
  const dailyActive = sum((point) => point.activeUsers)
  const peakActive = points.reduce((peak, point) => Math.max(peak, point.activeUsers), 0)
  return {
    sessions: sum((point) => point.sessions),
    messages: sum((point) => point.messages),
    activeUsers:
      points.length === 0
        ? 0
        : Math.min(USER_COUNT, Math.max(peakActive, Math.round(dailyActive / Math.sqrt(points.length)))),
    toolCalls: sum((point) => point.toolCalls),
  }
}

/** 指标与趋势：范围内的逐日数据、合计，以及紧挨在前的同长周期的合计 */
export function buildTrend(range: DateRange, now: number): TrendOverview {
  const points = pointsOf(range, now)
  return {
    range,
    points,
    totals: sumPoints(points),
    previous: sumPoints(pointsOf(previousRange(range), now)),
  }
}

/** 范围内各工具的调用次数，按次数倒序取前 limit 个 */
export function buildToolUsage(range: DateRange, now: number, limit = 8): ToolUsage[] {
  const totals = new Map<string, number>()
  for (const point of pointsOf(range, now)) {
    for (const [name, count] of Object.entries(point.tools)) {
      totals.set(name, (totals.get(name) ?? 0) + count)
    }
  }
  return [...totals.entries()]
    .map(([toolName, count]) => ({ toolName, label: TOOL_LABELS[toolName] ?? toolName, count }))
    .sort((a, b) => b.count - a.count || a.toolName.localeCompare(b.toolName))
    .slice(0, limit)
}

/** 各依赖服务的运行情况（静态演示值） */
export const SERVICES: readonly ServiceState[] = [
  { name: '后端服务', detail: 'webagent · 18080', state: 'ok' },
  { name: '数据库', detail: 'PostgreSQL', state: 'ok' },
  { name: '模型服务', detail: 'API 可达', state: 'ok' },
  { name: 'AgentScope Studio', detail: '未开启 WEBAGENT_STUDIO_ENABLED', state: 'off' },
]
