import type { MessageStatus, ThreadMessageLike } from '@assistant-ui/react'
import type { MessageView, ToolCallRecord } from '@/entities/message'

/** part 耗时形状（@assistant-ui/core 的 ToolCallTiming / MessagePartTiming：startedAt 必填、completedAt 可空） */
type PartTiming = { startedAt: number; completedAt?: number }

/** assistant 消息的部件数组形态（user 的 content 是 string，decorateReplay 已排除） */
type AssistantContent = Extract<ThreadMessageLike['content'], readonly unknown[]>

/**
 * 历史回放的收尾装饰（只服务没有块序列的老数据，见 replay-messages.ts）：给 fromAgUiMessages 的产物补上
 * 落库里的两样东西——
 * 1. 结束状态：stopped / error 覆写消息级 status 为 incomplete（cancelled / error）。
 *    自研过程组件（ProcessBlock / ReasoningBlock 的 StoppedMarker、ToolCallRow 的「已取消」）
 *    都按 incomplete 分支渲染，与实时中断后的形状一致；completed / 老数据不动，
 *    fromAgUiMessages 算出的 requires-action（ask_user 等待）原样保留。
 * 2. 耗时：把工具与思考的起止时间注入 part 的 timing——回放和实时走同一条渲染路径，
 *    组件的现成分支（`completedAt ?? (running ? now : undefined)`）直接点亮。
 *
 * 这两样都挂在 ThreadMessageLike 上，由 ExportedMessageRepository.fromArray 经
 * fromThreadMessageLike 收下（`status: status ?? fallbackStatus`，assistant 专属字段）。
 * 不可变处理：改动的项浅拷贝重建，user 消息与无标记消息原样返回。
 */
export function decorateReplay(
  items: readonly ThreadMessageLike[],
  rows: readonly MessageView[],
): ThreadMessageLike[] {
  const rowsById = new Map(rows.map((row) => [row.id, row]))
  return items.map((item) => {
    if (item.role !== 'assistant' || typeof item.content === 'string') return item
    const row = rowsById.get(item.id ?? '')
    if (!row) return item

    const content = decorateParts(item.content as AssistantContent, row)
    const status = replayStatus(row.status)
    if (content === item.content && status === undefined) return item
    return { ...item, content, ...(status !== undefined ? { status } : {}) }
  })
}

/**
 * stopped / error → incomplete；completed 与老数据 null 不覆写（undefined = 保持原 status）。
 * 块序列回放（blocks-to-messages）的 interrupted 判定也用它，一处定义两处用。
 */
export function replayStatus(status: MessageView['status']): MessageStatus | undefined {
  if (status === 'stopped') return { type: 'incomplete', reason: 'cancelled' }
  if (status === 'error') return { type: 'incomplete', reason: 'error' }
  return undefined
}

/** 注入 tool-call / reasoning part 的 timing；无标记的 part 数组原样返回 */
function decorateParts(content: AssistantContent, row: MessageView): AssistantContent {
  const callsById = new Map((row.toolCalls ?? []).map((call) => [call.toolCallId, call]))
  let changed = false
  const parts = content.map((part) => {
    if (!isRecord(part)) return part
    if (part.type === 'tool-call' && typeof part.toolCallId === 'string') {
      const timing = callTiming(callsById.get(part.toolCallId))
      if (!timing) return part
      changed = true
      return { ...part, timing }
    }
    if (part.type === 'reasoning') {
      const timing = thinkingTiming(row)
      if (!timing) return part
      changed = true
      return { ...part, timing }
    }
    return part
  })
  return (changed ? parts : content) as AssistantContent
}

/** 工具耗时：startedAt 才有得显示（endedAt 空说明被中断，completedAt 留空即可） */
function callTiming(call: ToolCallRecord | undefined): PartTiming | undefined {
  if (!call || call.startedAt == null) return undefined
  return { startedAt: call.startedAt, ...(call.endedAt != null ? { completedAt: call.endedAt } : {}) }
}

/** 思考耗时：首帧到结束（思考中被打断则 completedAt 留空） */
function thinkingTiming(row: MessageView): PartTiming | undefined {
  if (row.thinkingStartedAt == null) return undefined
  return {
    startedAt: row.thinkingStartedAt,
    ...(row.thinkingEndedAt != null ? { completedAt: row.thinkingEndedAt } : {}),
  }
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null
}
