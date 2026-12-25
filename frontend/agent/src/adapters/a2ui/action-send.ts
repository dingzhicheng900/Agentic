import type { CreateAppendMessage } from '@assistant-ui/react'
import { MESSAGE_KIND_USER_ACTION } from '@/entities/message'
import type { A2uiUserAction } from './a2ui-mapping'

/**
 * A2UI 画面动作的发送（thread.append 传输）：提交 = 一条用户操作消息 + 挂在它上面的运行，
 * 动作经 runConfig.custom 透传到 forwardedProps.runConfig.a2uiAction（后端 A2uiActionInput 双键识别）。
 * 取代库 hook useAgUiSendA2uiAction（它不产生本地消息，动作在界面上无痕）。
 */

/** 摘要总长上限：超长截断（content 列无长度约束，纯显示考虑） */
const MAX_SUMMARY = 200

/** thread 绑定的最小结构（runtime.thread，assistant-ui 提供的 append / 状态订阅） */
export interface A2uiActionThreadBinding {
  append(message: Exclude<CreateAppendMessage, string>): unknown
  getState(): { isRunning: boolean }
  subscribe(listener: () => void): () => void
}

/**
 * 动作的展示文本（用户操作消息的 content）：动作自带 userMessage 时直接用；
 * 否则「已通过界面卡片提交（动作名）：k=v、k=v」。集合值用「、」连接，其余非原始值序列化成 JSON。
 * 与后端 A2uiActionInput.summary 的兜底格式保持一致（格式以这里为准）。
 */
export function summarizeA2uiAction(action: A2uiUserAction): string {
  if (typeof action.userMessage === 'string' && action.userMessage.trim()) {
    return action.userMessage.trim()
  }
  const name = typeof action.name === 'string' && action.name ? action.name : '未命名动作'
  let text = `已通过界面卡片提交（${name}）`
  const context = action.context
  if (context && typeof context === 'object' && Object.keys(context).length > 0) {
    const entries = Object.entries(context)
      .map(([key, value]) => `${key}=${summaryValue(value)}`)
      .join('、')
    text += `：${entries}`
  }
  return text.length > MAX_SUMMARY ? `${text.slice(0, MAX_SUMMARY)}…` : text
}

/** 摘要里的单值：字符串原样、集合用「、」连接、其余（数字 / 布尔 / 嵌套结构）序列化成 JSON */
function summaryValue(value: unknown): string {
  if (value == null) return ''
  if (Array.isArray(value)) return value.map(summaryValue).join('、')
  if (typeof value === 'string') return value
  if (typeof value === 'number' || typeof value === 'boolean') return String(value)
  try {
    return JSON.stringify(value)
  } catch {
    return String(value)
  }
}

/**
 * 构造动作发送方：提交动作 = append 一条用户操作消息（kind=user_action，content 是摘要），
 * 运行挂在消息上（runConfig.custom 带动作）。「生成进行中先推迟、结束后再发」在这里排队实现，
 * 语义与库内 sendA2uiAction 的 defer 一致；同一时刻只保留最后一个排队动作（画面已锁定，防御）。
 * append 失败不回滚已出现的消息气泡，卡片保持锁定——刷新后以数据库为准（失败没有落库行，画面恢复可编辑）。
 */
export function createA2uiActionSender(thread: A2uiActionThreadBinding): (action: A2uiUserAction) => void {
  let pending: A2uiUserAction | null = null
  let unsubscribe: (() => void) | null = null

  const send = (action: A2uiUserAction) => {
    void thread.append({
      role: 'user',
      content: [{ type: 'text', text: summarizeA2uiAction(action) }],
      metadata: { custom: { kind: MESSAGE_KIND_USER_ACTION } },
      runConfig: { custom: { a2uiAction: { userAction: action } } },
    })
  }

  const flush = () => {
    if (pending === null || thread.getState().isRunning) return
    const action = pending
    pending = null
    unsubscribe?.()
    unsubscribe = null
    send(action)
  }

  return (action) => {
    if (pending !== null) return
    pending = action
    flush()
    if (pending !== null && unsubscribe === null) {
      unsubscribe = thread.subscribe(flush)
    }
  }
}
