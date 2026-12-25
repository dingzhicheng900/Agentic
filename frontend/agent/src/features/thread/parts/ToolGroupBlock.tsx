import type { PropsWithChildren } from 'react'
import { WrenchIcon } from 'lucide-react'
import type { ThreadGroupPart } from '@/components/assistant-ui/elements/thread.aui'
import { formatDuration } from '@/shared/lib/format'
import { threadCopy } from '../copy'
import { RunTimelineBlock } from './RunTimeline'
import { useTick } from './use-tick'

/**
 * components.ToolGroup：外层「工作记录」展开后的工具具体项，收成「工具调用 · N 个 · 12.4s」一行。
 * 默认折叠、点击开合（RunTimelineBlock 负责）；嵌套样式由 ProcessBlock 的 RunTimelineNestedScope 注入，
 * 单独渲染（回退到 registry 默认分组）时自动还原成顶层竖轨。
 * 「不落库」的悬浮说明与「已停止」标记在外层 ProcessBlock，本行不再重复。
 */
export function ToolGroupBlock({ group, children }: PropsWithChildren<{ group: ThreadGroupPart }>) {
  const running = group.status.type === 'running'

  const now = useTick(running)
  const startedAt = group.timing?.startedAt
  const endedAt = group.timing?.completedAt ?? (running ? now : undefined)
  const duration =
    startedAt === undefined || endedAt === undefined ? undefined : formatDuration(endedAt - startedAt)

  const meta = [group.indices.length > 0 ? threadCopy.toolCallsCount(group.indices.length) : undefined, duration]
    .filter(Boolean)
    .join(' · ')

  return (
    <RunTimelineBlock
      label={threadCopy.toolCalls}
      meta={meta || undefined}
      icon={<WrenchIcon aria-hidden className="size-3.5 shrink-0" />}
      running={running}
    >
      {children}
    </RunTimelineBlock>
  )
}
