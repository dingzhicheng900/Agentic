import { EventType, type BaseEvent, type CustomEvent } from '@ag-ui/core'
import { Observable, type OperatorFunction } from 'rxjs'

/**
 * A2A 远端进度翻译中间件（纯映射，vitest 直接测）。
 *
 * 后端 A2aDelegateTool 在工具执行期间发 AG-UI CUSTOM 事件，name 为 `a2a.progress`，
 * value 形如 `{ toolCallId, agent, channel: 'reasoning' | 'answer', delta }`。
 * 这里把它翻译成 assistant-ui 原生子作用域事件（SUBAGENT_STARTED + REASONING_MESSAGE_* / TEXT_MESSAGE_*），
 * 以 parentToolCallId 挂到 a2a_delegate 工具调用行下，复用子任务过程块的嵌套渲染；
 * 原 CUSTOM 事件不放行（否则会变成父消息上的无主 data 部件）。
 */

export const A2A_PROGRESS_EVENT = 'a2a.progress'

interface A2aProgressPayload {
  toolCallId?: unknown
  agent?: unknown
  channel?: unknown
  delta?: unknown
}

interface A2aRunState {
  runId: string
  reasoningMessageId?: string
  textMessageId?: string
}

function str(value: unknown): string | undefined {
  return typeof value === 'string' && value ? value : undefined
}

function payloadOf(event: BaseEvent): A2aProgressPayload | undefined {
  if (event.type !== EventType.CUSTOM) return undefined
  const name = (event as CustomEvent).name
  if (name !== A2A_PROGRESS_EVENT) return undefined
  const value = (event as CustomEvent).value
  return value && typeof value === 'object' ? (value as A2aProgressPayload) : {}
}

function closersOf(run: A2aRunState): BaseEvent[] {
  const closers: BaseEvent[] = []
  if (run.reasoningMessageId) {
    closers.push({
      type: EventType.REASONING_MESSAGE_END,
      messageId: run.reasoningMessageId,
      subagentRunId: run.runId,
    } as BaseEvent)
  }
  if (run.textMessageId) {
    closers.push({
      type: EventType.TEXT_MESSAGE_END,
      messageId: run.textMessageId,
      subagentRunId: run.runId,
    } as BaseEvent)
  }
  closers.push({ type: EventType.SUBAGENT_FINISHED, subagentRunId: run.runId } as BaseEvent)
  return closers
}

/** 翻译操作符：CUSTOM `a2a.progress` → 嵌套作用域事件；工具返回结果、轮次结束时收尾已开的块。 */
export function translateA2aProgress(): OperatorFunction<BaseEvent, BaseEvent> {
  return (source) =>
    new Observable<BaseEvent>((subscriber) => {
      const runs = new Map<string, A2aRunState>()

      const close = (toolCallId: string): BaseEvent[] => {
        const run = runs.get(toolCallId)
        if (!run) return []
        runs.delete(toolCallId)
        return closersOf(run)
      }

      const closeAll = (): BaseEvent[] => {
        const closers: BaseEvent[] = []
        for (const toolCallId of [...runs.keys()]) {
          closers.push(...close(toolCallId))
        }
        return closers
      }

      return source.subscribe({
        next: (event) => {
          if (event.type === EventType.RUN_STARTED) {
            runs.clear()
            subscriber.next(event)
            return
          }
          if (event.type === EventType.RUN_FINISHED || event.type === EventType.RUN_ERROR) {
            for (const closer of closeAll()) subscriber.next(closer)
            subscriber.next(event)
            return
          }
          if (event.type === EventType.TOOL_CALL_RESULT) {
            const toolCallId = str((event as { toolCallId?: unknown }).toolCallId)
            if (toolCallId) {
              for (const closer of close(toolCallId)) subscriber.next(closer)
            }
            subscriber.next(event)
            return
          }

          const payload = payloadOf(event)
          if (!payload) {
            subscriber.next(event)
            return
          }
          const toolCallId = str(payload.toolCallId)
          const delta = str(payload.delta)
          if (!toolCallId || !delta) return

          let run = runs.get(toolCallId)
          if (!run) {
            const runId = `a2a:${toolCallId}`
            run = { runId }
            runs.set(toolCallId, run)
            subscriber.next({
              type: EventType.SUBAGENT_STARTED,
              subagentRunId: runId,
              name: str(payload.agent) ?? toolCallId,
              parentToolCallId: toolCallId,
            } as BaseEvent)
          }

          if (payload.channel === 'reasoning') {
            if (!run.reasoningMessageId) {
              run.reasoningMessageId = `${run.runId}#reasoning`
              subscriber.next({
                type: EventType.REASONING_MESSAGE_START,
                messageId: run.reasoningMessageId,
                role: 'reasoning',
                subagentRunId: run.runId,
              } as BaseEvent)
            }
            subscriber.next({
              type: EventType.REASONING_MESSAGE_CONTENT,
              messageId: run.reasoningMessageId,
              delta,
              subagentRunId: run.runId,
            } as BaseEvent)
          } else {
            if (!run.textMessageId) {
              run.textMessageId = `${run.runId}#text`
              subscriber.next({
                type: EventType.TEXT_MESSAGE_START,
                messageId: run.textMessageId,
                subagentRunId: run.runId,
              } as BaseEvent)
            }
            subscriber.next({
              type: EventType.TEXT_MESSAGE_CONTENT,
              messageId: run.textMessageId,
              delta,
              subagentRunId: run.runId,
            } as BaseEvent)
          }
        },
        error: (error) => subscriber.error(error),
        complete: () => subscriber.complete(),
      })
    })
}
