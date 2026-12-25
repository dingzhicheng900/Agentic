import {
  Bot,
  BotMessageSquare,
  CalendarClock,
  CalendarDays,
  CalendarPlus,
  CalendarX,
  ClipboardList,
  FilePen,
  FileText,
  FolderOpen,
  Globe,
  History,
  LayoutTemplate,
  ListTodo,
  MessageCircleQuestion,
  MemoryStick,
  Pencil,
  Search,
  Send,
  Sparkles,
  Terminal,
  Wrench,
  type LucideIcon,
} from 'lucide-react'
import { ASK_USER_TOOL, RENDER_A2UI_TOOL } from '@/shared/constants/a2ui'

/**
 * 工具名 → 中文展示的映射（纯前端，不需要后端配合）。
 * 名字取自 AgentScope 2.0.5 harness 的内置工具（见 `参考/agentscope-java-2.0.5/docs/harness/`）；
 * 文案风格照「中文动宾短句」，不是逐词翻译英文标识符。
 * 界面骨架文案（「参数 N 项」「返回结果」「未登记」这类）在 features/thread/copy.ts，不在这里。
 */
export type ToolCatalogEntry = {
  /** 中文动宾短句，直接给用户看 */
  label: string
  /** 一句话说明这个工具在干什么 */
  description: string
  icon: LucideIcon
}

const CATALOG: Record<string, ToolCatalogEntry> = {
  // harness 的 shell 工具名就是 execute（见 参考/agentscope-java-2.0.5/docs/harness/filesystem.md）
  execute: { label: '执行命令', description: '在工作目录里跑一条 shell 命令', icon: Terminal },
  execute_shell_command: { label: '执行命令', description: '在工作目录里跑一条 shell 命令', icon: Terminal },
  read_file: { label: '读取文件', description: '查看文件内容', icon: FileText },
  write_file: { label: '写入文件', description: '新建或覆盖文件', icon: FilePen },
  edit_file: { label: '修改文件', description: '按差异改动文件片段', icon: Pencil },
  grep_files: { label: '搜索关键字', description: '在文件内容里查关键字', icon: Search },
  glob_files: { label: '匹配文件路径', description: '按 glob 模式找文件', icon: FolderOpen },
  list_files: { label: '列出目录', description: '列出目录下的文件', icon: FolderOpen },
  web_search: { label: '网络搜索', description: '联网检索资料', icon: Globe },
  todo_write: { label: '更新待办', description: '记录并更新本轮任务清单', icon: ListTodo },
  plan_write: { label: '记录计划', description: '写下分步计划', icon: ClipboardList },
  plan_enter: { label: '进入计划模式', description: '开始规划，暂不动手', icon: ClipboardList },
  plan_exit: { label: '退出计划模式', description: '结束规划，回到执行', icon: ClipboardList },
  memory_search: { label: '检索记忆', description: '从长期记忆里找相关内容', icon: MemoryStick },
  memory_get: { label: '读取记忆', description: '取出某条记忆', icon: MemoryStick },
  session_search: { label: '搜索历史会话', description: '在过往会话里找内容', icon: History },
  agent_spawn: { label: '派发子任务', description: '开一个子 agent 干活', icon: Bot },
  agent_send: { label: '通知子任务', description: '给子 agent 传话', icon: Send },
  agent_list: { label: '列出子任务', description: '列出还在的子 agent 实例', icon: Bot },
  agent_release: { label: '释放子任务', description: '释放空闲的子 agent', icon: Bot },
  task_output: { label: '取后台结果', description: '按任务 id 取后台任务结果', icon: Bot },
  wait_async_results: { label: '等待子任务结果', description: '等异步任务跑完', icon: Bot },
  task_cancel: { label: '取消后台任务', description: '停掉正在跑的后台任务', icon: Bot },
  task_list: { label: '列出后台任务', description: '看所有后台任务和状态', icon: Bot },
  load_skill_through_path: { label: '加载技能', description: '按路径载入一个技能', icon: Sparkles },
  available_skills: { label: '查看可用技能', description: '列出能用的技能', icon: Sparkles },
  task: { label: '执行子任务', description: '处理一个子任务', icon: Bot },
  // A2UI 后端工具（画面本身由独立展示的 A2uiSurfacePart 渲染，这两行只在过程状态文字里出现）
  [ASK_USER_TOOL]: { label: '向用户提问', description: '展示一张可选可填的提问卡片', icon: MessageCircleQuestion },
  [RENDER_A2UI_TOOL]: { label: '生成界面', description: '按 A2UI 规范生成一段交互界面', icon: LayoutTemplate },
  // 觅室小助的会议室工具
  query_meeting_rooms: { label: '查询会议室', description: '按时间段和人数查询空闲会议室', icon: CalendarDays },
  book_meeting_room: { label: '预订会议室', description: '预订指定房间和时间段', icon: CalendarPlus },
  cancel_meeting_booking: { label: '取消预订', description: '取消当前用户的会议室预订', icon: CalendarX },
  reschedule_meeting_booking: { label: '改期预订', description: '修改当前用户预订的时间段', icon: CalendarClock },
  // A2A 委派（远端智能体名单来自 Nacos AI Registry，对端如 agent/expressagent 快递小助）
  a2a_delegate: { label: '委派远程智能体', description: '把任务委派给 Nacos 上登记的 A2A 智能体', icon: BotMessageSquare },
}

export type ToolDescription = ToolCatalogEntry & {
  /** 后端给的原始工具名（未登记时是唯一可展示的信息） */
  toolName: string
  /** false = 目录里没收录，界面要标「未登记」，不能只丢一个英文标识符给用户 */
  registered: boolean
}

const FALLBACK_ICON = Wrench

/** 未登记工具的中文兜底标签：正文仍显示原始标识符，但主标题是中文 */
const UNREGISTERED_LABEL = '调用工具'

export function describeTool(toolName: string | undefined | null): ToolDescription {
  const name = (toolName ?? '').trim()
  const entry = CATALOG[name]
  if (entry) return { ...entry, toolName: name, registered: true }
  return {
    label: UNREGISTERED_LABEL,
    description: '',
    icon: FALLBACK_ICON,
    toolName: name,
    registered: false,
  }
}

/** 目录条目，供单测与调试用 */
export const toolCatalog = CATALOG
