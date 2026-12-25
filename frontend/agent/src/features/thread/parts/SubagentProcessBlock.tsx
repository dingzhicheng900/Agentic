import { BotIcon } from 'lucide-react'
import type { ThreadMessage, ToolCallMessagePart } from '@assistant-ui/react'
import { threadCopy } from '../copy'
import { RunTimelineBlock } from './RunTimeline'
import { ToolCallRow } from './ToolCallRow'

/**
 * spawn 工具调用（agent_spawn）行下方的子任务过程块。数据来自 tool-call 部件的 `messages`
 * 字段——assistant-ui 的 AG-UI runtime 把带 subagentRunId 的作用域事件（由
 * adapters/agui/subagent-events.ts 翻译而来）投影成嵌套 assistant 消息，并以
 * `parentToolCallId` 挂到对应工具调用上；名字与说明在 metadata.custom.agui（AG_UI_METADATA_NAMESPACE）。
 * 只在实时流里存在：子任务过程不落库，刷新后只剩 spawn 行与它的返回（预期边界）。
 */

/** assistant-ui AG-UI runtime 给嵌套消息写 run 元数据用的命名空间键（AG_UI_METADATA_NAMESPACE 的字面值） */
const AGUI_METADATA_KEY = 'agui'

interface SubagentRunMeta {
  name?: string
  description?: string
}

function metaOf(message: ThreadMessage): SubagentRunMeta {
  const custom = (message.metadata as { custom?: Record<string, unknown> } | undefined)?.custom?.[AGUI_METADATA_KEY]
  if (!custom || typeof custom !== 'object') return {}
  const record = custom as Record<string, unknown>
  return {
    name: typeof record.name === 'string' && record.name ? record.name : undefined,
    description: typeof record.description === 'string' && record.description ? record.description : undefined,
  }
}

export function SubagentProcessBlock({ messages }: { messages: readonly ThreadMessage[] }) {
  if (messages.length === 0) return null
  return (
    <>
      {messages.map((message) => (
        <SubagentRun key={message.id} message={message} />
      ))}
    </>
  )
}

function SubagentRun({ message }: { message: ThreadMessage }) {
  const meta = metaOf(message)
  const running = message.status?.type === 'running'

  return (
    <RunTimelineBlock
      label={
        <>
          {threadCopy.subagentRun}
          <span className="font-normal opacity-80">· {meta.name ?? threadCopy.subagentUnnamed}</span>
        </>
      }
      icon={<BotIcon aria-hidden className="size-3.5 shrink-0" />}
      hint={meta.description}
      running={running}
    >
      <div className="flex flex-col gap-1.5">
        {message.content.map((part, index) => {
          if (part.type === 'text') {
            return (
              part.text.trim() && (
                <p key={index} className="text-foreground/90 text-xs leading-relaxed whitespace-pre-wrap">
                  {part.text}
                </p>
              )
            )
          }
          if (part.type === 'reasoning') {
            return (
              part.text.trim() && (
                <p key={index} className="text-muted-foreground text-xs leading-relaxed whitespace-pre-wrap italic">
                  {part.text}
                </p>
              )
            )
          }
          if (part.type === 'tool-call') {
            return (
              <SubagentToolCall
                key={part.toolCallId}
                part={part as ToolCallMessagePart}
              />
            )
          }
          return null
        })}
        {message.content.length === 0 && (
          <p className="text-muted-foreground/70 text-xs">{threadCopy.subagentNoContent}</p>
        )}
      </div>
    </RunTimelineBlock>
  )
}

/** 子任务里的工具调用复用主工具行的渲染；部件上没有状态与回调，按结果是否到达推导，回调给桩 */
function SubagentToolCall({ part }: { part: ToolCallMessagePart }) {
  const status = part.isError
    ? ({ type: 'incomplete', reason: 'error' } as const)
    : part.result !== undefined
      ? ({ type: 'complete', reason: 'unknown' } as const)
      : ({ type: 'running' } as const)
  return (
    <ToolCallRow
      {...part}
      argsText={part.argsText ?? ''}
      status={status}
      timing={undefined}
      addResult={() => {}}
      resume={() => {}}
      respondToApproval={async () => {}}
    />
  )
}
