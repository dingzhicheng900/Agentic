import { EventType, type BaseEvent, type CustomEvent } from '@ag-ui/core'
import { Observable, type OperatorFunction } from 'rxjs'

/**
 * 子 agent 事件翻译中间件（纯映射，vitest 直接测）。
 *
 * 后端契约（AgentScope 2.0.5 AG-UI 适配默认行为）：同步 spawn 的子 agent 中间事件不映射为
 * 原生 TEXT_MESSAGE_* / TOOL_CALL_*，而是 AG-UI CUSTOM 事件，name 为 `subagent.*`，value 形如
 * `{ source, type, delta?/name?/replyId?/toolCallId?, toolName?, state? }`——source 是
 * "父会话id/agentId/子会话id" 路径，type 是 AgentScope 的事件名（AGENT_START、TEXT_BLOCK_DELTA 等）。
 *
 * assistant-ui 的 AG-UI runtime 原生支持子 agent 模型：事件带 `subagentRunId` 就缓冲进独立作用域，
 * SUBAGENT_STARTED 带 `parentToolCallId` 就把整个子 run 投影成父工具调用部件上的嵌套消息
 * （tool-call 部件的 `messages` 字段）。本中间件把 CUSTOM 原样事件改写成这套原生事件并从下游去掉
 * （放行会让它变成无主 data 部件）；RAW（子 agent 未逐一映射的其余事件）照常透传，runtime 会忽略。
 */

/** spawn 工具名：其 TOOL_CALL_START..TOOL_CALL_RESULT 之间到达的子 agent 事件归属它 */
export const AGENT_SPAWN_TOOL = 'agent_spawn'

const SUBAGENT_PREFIX = 'subagent.'

/** CUSTOM 事件 value 的字段（后端 SubagentEventConverter 的 payload） */
interface SubagentPayload {
  source?: unknown
  type?: unknown
  delta?: unknown
  name?: unknown
  replyId?: unknown
  toolCallId?: unknown
  toolName?: unknown
  state?: unknown
  toolCallCount?: unknown
}

/** 一个子 agent run 的翻译状态：归属的 spawn 工具调用 + 已开合的思考/文本块 */
interface SubagentRunState {
  parentToolCallId?: string
  /** 已发过 REASONING_START 时持有块 id，AGENT_END 时据此补 REASONING_END */
  reasoningMessageId?: string
  /** 已发过 TEXT_MESSAGE_START 时持有块 id，AGENT_END 时据此补 TEXT_MESSAGE_END */
  textMessageId?: string
}

function payloadOf(event: BaseEvent): SubagentPayload | undefined {
  if (event.type !== EventType.CUSTOM) return undefined
  const name = (event as CustomEvent).name
  if (typeof name !== 'string' || !name.startsWith(SUBAGENT_PREFIX)) return undefined
  const value = (event as CustomEvent).value
  return value && typeof value === 'object' ? (value as SubagentPayload) : {}
}

/** source 路径里取第 i 段（"父会话/agentId/子会话" → 1 是 agentId），取不到返回 undefined */
export function sourceSegment(source: string | undefined, index: number): string | undefined {
  if (!source) return undefined
  const segment = source.split('/')[index]
  return segment || undefined
}

function str(value: unknown): string | undefined {
  return typeof value === 'string' && value ? value : undefined
}

/**
 * 翻译操作符：CUSTOM `subagent.*` → 原生 SUBAGENT_* / TEXT_MESSAGE_* / REASONING_* /
 * TOOL_CALL_*（都带 subagentRunId），原事件不再放行。spawn 工具调用的归属用 FIFO 对齐：
 * 主 agent 的 TOOL_CALL_START(agent_spawn) 先于子事件到达（官方时序），AGENT_START 按
 * 到达顺序认领最老的未决 spawn；同步多路 spawn 时也是按序 START。
 */
export function translateSubagentEvents(): OperatorFunction<BaseEvent, BaseEvent> {
  return (source) =>
    new Observable<BaseEvent>((subscriber) => {
      /** 未决 spawn 工具调用的 FIFO（TOOL_CALL_RESULT 认领后移除） */
      let openSpawns: string[] = []
      const runs = new Map<string, SubagentRunState>()
      return source.subscribe({
        next: (event) => {
          if (event.type === EventType.RUN_STARTED) {
            // 一轮一清：上一轮的归属状态不该渗到这一轮
            openSpawns = []
            runs.clear()
            subscriber.next(event)
            return
          }
          if (event.type === EventType.TOOL_CALL_START) {
            const start = event as { toolCallId?: unknown; toolCallName?: unknown }
            if (start.toolCallName === AGENT_SPAWN_TOOL && str(start.toolCallId)) {
              openSpawns.push(start.toolCallId as string)
            }
            subscriber.next(event)
            return
          }
          if (event.type === EventType.TOOL_CALL_RESULT) {
            const result = event as { toolCallId?: unknown }
            const id = str(result.toolCallId)
            if (id) openSpawns = openSpawns.filter((spawn) => spawn !== id)
            subscriber.next(event)
            return
          }

          const payload = payloadOf(event)
          if (!payload) {
            subscriber.next(event)
            return
          }

          const source_ = str(payload.source)
          for (const translated of translate(source_, str(payload.type), payload, openSpawns, runs)) {
            subscriber.next(translated)
          }
        },
        error: (error) => subscriber.error(error),
        complete: () => subscriber.complete(),
      })
    })
}

/**
 * 单个 CUSTOM 子事件 → 若干原生事件。不认识的 type 返回空（连同原事件一起丢弃：
 * 放行会成为父消息上的无主 data 部件）。
 */
function translate(
  source: string | undefined,
  type: string | undefined,
  payload: SubagentPayload,
  openSpawns: readonly string[],
  runs: Map<string, SubagentRunState>,
): BaseEvent[] {
  if (!source || !type) return []
  const runId = source

  switch (type) {
    case 'AGENT_START': {
      if (runs.has(runId)) return []
      // 认领不到 spawn 工具调用就整条 run 丢弃：没有 parentToolCallId 的作用域事件会被
      // assistant-ui 并进父消息（reachable 兜底），反而污染主消息
      const parentToolCallId = openSpawns[0]
      if (!parentToolCallId) return []
      runs.set(runId, { parentToolCallId })
      return [
        {
          type: EventType.SUBAGENT_STARTED,
          subagentRunId: runId,
          name: str(payload.name) ?? sourceSegment(source, 1) ?? runId,
          parentToolCallId,
        } as BaseEvent,
      ]
    }
    case 'AGENT_END': {
      const state = runs.get(runId)
      if (!state) return []
      runs.delete(runId)
      const closers: BaseEvent[] = []
      if (state.reasoningMessageId) {
        // 消息级配对：REASONING_MESSAGE_CONTENT 的前置与收尾都是 REASONING_MESSAGE_*（协议状态机校验）
        closers.push({ type: EventType.REASONING_MESSAGE_END, messageId: state.reasoningMessageId, subagentRunId: runId } as BaseEvent)
      }
      if (state.textMessageId) {
        closers.push({ type: EventType.TEXT_MESSAGE_END, messageId: state.textMessageId, subagentRunId: runId } as BaseEvent)
      }
      closers.push({ type: EventType.SUBAGENT_FINISHED, subagentRunId: runId } as BaseEvent)
      return closers
    }
    case 'THINKING_BLOCK_DELTA': {
      const state = runs.get(runId)
      if (!state) return []
      if (!state.reasoningMessageId) {
        state.reasoningMessageId = `${runId}#thinking`
        return [
          // role: "reasoning" 必填不设默认（协议 schema），缺了会被 @ag-ui/client 的校验拒绝
          { type: EventType.REASONING_MESSAGE_START, messageId: state.reasoningMessageId, role: 'reasoning', subagentRunId: runId } as BaseEvent,
          deltaEvent(EventType.REASONING_MESSAGE_CONTENT, state.reasoningMessageId, payload, runId),
        ]
      }
      return [deltaEvent(EventType.REASONING_MESSAGE_CONTENT, state.reasoningMessageId, payload, runId)]
    }
    case 'TEXT_BLOCK_DELTA': {
      const state = runs.get(runId)
      if (!state) return []
      if (!state.textMessageId) {
        state.textMessageId = `${runId}#text`
        return [
          { type: EventType.TEXT_MESSAGE_START, messageId: state.textMessageId, subagentRunId: runId } as BaseEvent,
          deltaEvent(EventType.TEXT_MESSAGE_CONTENT, state.textMessageId, payload, runId),
        ]
      }
      return [deltaEvent(EventType.TEXT_MESSAGE_CONTENT, state.textMessageId, payload, runId)]
    }
    case 'TOOL_CALL_START':
      // run 未认领成功（如 spawn 已先返回的后台型流程）时全部丢弃：没有 SUBAGENT_STARTED
      // 的作用域事件会被 assistant-ui 并进父消息，反而污染主消息
      if (!runs.has(runId)) return []
      // toolCallId 与 toolCallName 都是 schema 必填；payload 缺任一就丢弃这帧
      if (!str(payload.toolCallId) || !str(payload.toolName)) return []
      return [
        {
          type: EventType.TOOL_CALL_START,
          toolCallId: str(payload.toolCallId),
          toolCallName: str(payload.toolName),
          subagentRunId: runId,
        } as BaseEvent,
      ]
    case 'TOOL_CALL_END':
      if (!runs.has(runId) || !str(payload.toolCallId)) return []
      return [
        { type: EventType.TOOL_CALL_END, toolCallId: str(payload.toolCallId), subagentRunId: runId } as BaseEvent,
      ]
    case 'TOOL_RESULT_END':
      if (!runs.has(runId) || !str(payload.toolCallId)) return []
      // 后端 CUSTOM payload 只带 state 不带结果内容：空结果收行（最终结论在 spawn 的返回里）；
      // messageId 是 schema 必填（后端自己的 TOOL_CALL_RESULT 也带），这里合成块 id
      return [
        {
          type: EventType.TOOL_CALL_RESULT,
          toolCallId: str(payload.toolCallId),
          content: '',
          messageId: `${runId}#${str(payload.toolCallId)}-result`,
          subagentRunId: runId,
        } as BaseEvent,
      ]
    default:
      // REQUIRE_USER_CONFIRM 等暂不展示
      return []
  }
}

function deltaEvent(type: EventType, messageId: string, payload: SubagentPayload, runId: string): BaseEvent {
  return { type, messageId, delta: typeof payload.delta === 'string' ? payload.delta : '', subagentRunId: runId } as BaseEvent
}
