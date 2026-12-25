import type { ThreadMessageLike } from '@assistant-ui/react'
import type { MessageBlock, MessageView, ToolCallRecord } from '@/entities/message'
import { replayStatus } from './replay-decoration'

/** assistant 消息的部件数组形态（user 的 content 是 string，这里只处理 assistant） */
type AssistantContent = Extract<ThreadMessageLike['content'], readonly unknown[]>
type Part = AssistantContent[number]
type ToolCallPart = Extract<Part, { type: 'tool-call' }>
type ToolArgs = NonNullable<ToolCallPart['args']>
/** 部件耗时（@assistant-ui/core 的 ToolCallTiming / MessagePartTiming：startedAt 必填、completedAt 可空） */
type PartTiming = NonNullable<ToolCallPart['timing']>

/** 部件与耗时两样都要么带上、要么不带 */
type WithTiming = { timing: PartTiming } | Record<never, never>
type WithStatus = { status: ThreadMessageLike['status'] } | Record<never, never>

/**
 * 块序列 → 助手消息，与实时渲染同构：一轮回复还原成「多条助手消息 × 有序部件」，
 * 思考、一句话、工具、再思考……的排布和消息分界与生成时逐块对应。
 *
 * 一轮回复生成时，assistant-ui 的实时聚合器（@assistant-ui/react-ag-ui 的 RunAggregator）把事件按到达顺序
 * 排成部件，并按一条规则拆消息：**上一段正文之后又出现一段新正文，就另起一条消息，上一条末尾连续的思考块
 * 随新正文一起带走**（beginDistinctTextMessage / takeTrailingReasoning）。AgentScope 给每段正文一个新
 * messageId，所以模型每说一句话就换一条消息。这里对着同一条规则把落库的块序列拆回去。
 *
 * 不走 AG-UI 消息再过 fromAgUiMessages：AG-UI 的 assistant 记录只有「一段正文 + 若干工具调用」，
 * 表达不了「同一条消息里工具调用之后还有思考」，刷新后过程区被拍平正是从那里来的。
 */
export function blocksToMessages(row: MessageView): ThreadMessageLike[] {
  const groups = splitByLiveRule(row.blocks ?? [])
  return groups.map((blocks, index) => {
    const parts = toParts(blocks, row.toolCalls ?? [])
    return {
      id: index === 0 ? row.id : `${row.id}:${index}`,
      role: 'assistant' as const,
      content: parts,
      ...statusFor(row, parts, index === groups.length - 1),
    }
  })
}

/**
 * 实时聚合器的拆分规则。seenText 对应它的 lastTextMessageId：本轮第一段正文不拆，
 * 之后每一段新正文都另起一条消息，并把上一条末尾连续的思考块挪到新消息开头；其余块按出现顺序留在当前消息。
 */
function splitByLiveRule(blocks: readonly MessageBlock[]): MessageBlock[][] {
  const groups: MessageBlock[][] = []
  let current: MessageBlock[] = []
  let seenText = false
  for (const block of blocks) {
    if (block.kind === 'text' && seenText) {
      const carried: MessageBlock[] = []
      while (current.length > 0 && current[current.length - 1]?.kind === 'reasoning') {
        carried.unshift(current.pop() as MessageBlock)
      }
      groups.push(current)
      current = carried
    }
    if (block.kind === 'text') seenText = true
    current.push(block)
  }
  groups.push(current)
  return groups
}

/**
 * 块 → 部件，顺序不变。全是空白的正文块照留：它不渲染（fromThreadMessageLike 丢掉空白正文部件，
 * 实时同样不物化），但消息分界靠它。块指向的工具调用不在时跳过，不留悬空部件。
 */
function toParts(blocks: readonly MessageBlock[], calls: readonly ToolCallRecord[]): Part[] {
  const parts: Part[] = []
  for (const block of blocks) {
    if (block.kind === 'reasoning') {
      parts.push({ type: 'reasoning', text: block.text ?? '', ...timing(block.startedAt, block.endedAt) })
    } else if (block.kind === 'text') {
      parts.push({ type: 'text', text: block.text ?? '' })
    } else {
      const call = calls.find((candidate) => candidate.toolCallId === block.toolCallId)
      if (call) parts.push(toolCallPart(call))
    }
  }
  return parts
}

/**
 * 工具调用部件，形状与 fromAgUiMessages 的产物一致：参数原文照带、能解析成对象才给 args，
 * 结果文本是 JSON 就解析（与它对 tool 消息 content 的处理相同），起止时间进 timing。
 */
function toolCallPart(call: ToolCallRecord): Part {
  const argsText = call.arguments ?? ''
  const parsed = parseJsonOrText(argsText)
  return {
    type: 'tool-call',
    toolCallId: call.toolCallId,
    toolName: call.toolName,
    argsText,
    ...(isPlainObject(parsed) ? { args: parsed as ToolArgs } : {}),
    ...(call.result != null ? { result: parseJsonOrText(call.result) } : {}),
    ...timing(call.startedAt, call.endedAt),
  }
}

function parseJsonOrText(text: string): unknown {
  if (!text) return text
  try {
    return JSON.parse(text)
  } catch {
    return text
  }
}

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

/** startedAt 才有耗时可显示；endedAt 为空说明被中断，completedAt 留空 */
function timing(startedAt: number | null, endedAt: number | null): WithTiming {
  if (startedAt == null) return {}
  return { timing: { startedAt, ...(endedAt != null ? { completedAt: endedAt } : {}) } }
}

/**
 * 消息状态对齐实时。被中断 / 出错只落在最后一条——前面的消息在下一段正文开始时就已 complete；
 * 但前面的消息若还有没出结果的工具调用，实时里它跟着本轮一起收尾，同样标中断。
 * 没出结果的工具调用 → requires-action（ask_user 等待回答）。其余不设，交给 fromArray 兜底。
 */
function statusFor(row: MessageView, parts: readonly Part[], isLast: boolean): WithStatus {
  const pending = parts.some((part) => part.type === 'tool-call' && part.result === undefined)
  const interrupted = replayStatus(row.status)
  if (interrupted && (isLast || pending)) return { status: interrupted }
  if (pending) return { status: { type: 'requires-action', reason: 'tool-calls' } }
  return {}
}
