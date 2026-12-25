import { useState, type ComponentProps } from 'react'
import { ChevronRightIcon, CircleAlertIcon, Loader2Icon, TriangleAlertIcon } from 'lucide-react'
import type { ThreadComponents } from '@/components/assistant-ui/elements/thread.aui'
import { cn } from '@/lib/utils'
import { formatDuration } from '@/shared/lib/format'
import { describeTool } from '@/adapters/agui'
import { threadCopy } from '../copy'
import { useTick } from './use-tick'
import { SubagentProcessBlock } from './SubagentProcessBlock'

type ToolCallRowProps = ComponentProps<NonNullable<ThreadComponents['ToolFallback']>>

/** 工具结果可能是字符串、对象或 undefined；统一成可阅读的等宽文本 */
function resultAsText(value: unknown): string {
  if (value === undefined || value === null) return ''
  if (typeof value === 'string') return value
  try {
    return JSON.stringify(value, null, 2)
  } catch {
    return String(value)
  }
}

/**
 * components.ToolFallback：一行一个工具调用。
 * 工具名走 adapters/agui/tool-catalog 的中文映射（修 B4），结果区标题是中文「返回结果」（修 B3），
 * 参数与结果默认收起成一行摘要，展开后才显示等宽原文。
 * 状态：进行中 = 赭石转圈 + 文字扫光；已完成 = 6px 实心圆点（一次 150ms 缩放入场，不弹跳）；失败 / 取消 = 危险色图标。
 */
export function ToolCallRow(props: ToolCallRowProps) {
  const { toolName, args, argsText, result, isError, status, timing, messages } = props
  const tool = describeTool(toolName)
  const ToolIcon = tool.icon
  const [open, setOpen] = useState(false)

  const running = status.type === 'running'
  const waiting = status.type === 'requires-action'
  const broken = isError === true
  const cancelled = !broken && status.type === 'incomplete'
  const done = !running && !waiting && !broken && !cancelled

  const now = useTick(running)
  const startedAt = timing?.startedAt
  const endedAt = timing?.completedAt ?? (running ? now : undefined)
  const duration =
    startedAt === undefined || endedAt === undefined ? undefined : formatDuration(endedAt - startedAt)

  const statusLabel = running
    ? threadCopy.toolRunning
    : broken
      ? threadCopy.toolFailed
      : cancelled
        ? threadCopy.toolCancelled
        : waiting
          ? threadCopy.toolWaiting
          : undefined

  const argCount = args && typeof args === 'object' ? Object.keys(args).length : 0
  const resultTextValue = resultAsText(result)
  const detail = argsText || resultTextValue

  return (
    <div data-slot="tool-call-row" className="my-0.5">
      <button
        type="button"
        onClick={() => setOpen((value) => !value)}
        aria-expanded={open}
        title={tool.description || tool.toolName}
        className="text-muted-foreground hover:text-foreground flex w-full items-center gap-1.5 rounded py-1 text-start text-xs pointer-coarse:min-h-10"
      >
        {running ? (
          <Loader2Icon
            aria-hidden
            className="text-ochre size-3.5 shrink-0 animate-spin motion-reduce:animate-none"
          />
        ) : broken ? (
          <TriangleAlertIcon aria-hidden className="text-destructive size-3.5 shrink-0" />
        ) : cancelled || waiting ? (
          <CircleAlertIcon
            aria-hidden
            className={cn('size-3.5 shrink-0', cancelled && 'text-destructive')}
          />
        ) : (
          <span
            aria-hidden
            className="bg-ok animate-in zoom-in-50 size-1.5 shrink-0 rounded-full duration-150 motion-reduce:animate-none"
          />
        )}
        <ToolIcon aria-hidden className="size-3.5 shrink-0 opacity-70" />
        <span
          className={cn(
            'truncate font-medium',
            running
              ? 'text-ochre-ink shimmer motion-reduce:animate-none'
              : done && 'text-foreground',
          )}
        >
          {tool.label}
        </span>
        {!tool.registered && (
          <span className="bg-muted text-muted-foreground shrink-0 rounded px-1 py-px text-[10px]">
            {threadCopy.unregistered}
          </span>
        )}
        <code className="text-muted-foreground/70 hidden shrink-0 font-mono text-[10px] sm:inline">
          {tool.toolName}
        </code>
        {statusLabel && (
          <span className={cn('shrink-0', (broken || cancelled) && 'text-destructive')}>
            {statusLabel}
          </span>
        )}
        {duration && <span className="ms-auto shrink-0 tabular-nums opacity-80">{duration}</span>}
        {detail && (
          <ChevronRightIcon
            aria-hidden
            className={cn(
              'size-3.5 shrink-0 transition-transform',
              !duration && 'ms-auto',
              open && 'rotate-90',
            )}
          />
        )}
      </button>

      {open && detail && (
        <div className="flex flex-col gap-1.5 pb-1.5">
          <p className="text-muted-foreground">
            {argCount > 0 ? threadCopy.argsSummary(argCount) : threadCopy.noArgs}
          </p>
          {argsText && (
            <pre className="border-line bg-background/70 max-h-56 overflow-auto rounded border p-2 font-mono text-[11px] break-all whitespace-pre-wrap">
              {argsText}
            </pre>
          )}
          <p className="text-muted-foreground">{threadCopy.resultTitle}</p>
          {resultTextValue ? (
            <pre className="border-line bg-background/70 max-h-56 overflow-auto rounded border p-2 font-mono text-[11px] break-all whitespace-pre-wrap">
              {resultTextValue}
            </pre>
          ) : (
            <p className="text-muted-foreground/70">{threadCopy.noResult}</p>
          )}
        </div>
      )}

      {/* spawn 工具调用带嵌套子任务消息（assistant-ui AG-UI runtime 按 parentToolCallId 挂上来）：
          过程块常驻在行下方，不随展开收起——它是这轮工作的主体，藏起来反而看不懂 spawn 在忙什么 */}
      {messages && messages.length > 0 && (
        <div className="ps-3">
          <SubagentProcessBlock messages={messages} />
        </div>
      )}
    </div>
  )
}
