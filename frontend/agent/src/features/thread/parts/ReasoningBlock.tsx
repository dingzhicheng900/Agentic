import type { PropsWithChildren } from 'react'
import { BrainIcon } from 'lucide-react'
import type { ThreadGroupPart } from '@/components/assistant-ui/elements/thread.aui'
import { formatDuration } from '@/shared/lib/format'
import { threadCopy } from '../copy'
import { RunTimelineBlock } from './RunTimeline'
import { useTick } from './use-tick'
import { StoppedMarker } from './StoppedMarker'

/**
 * components.ReasoningGroup：外层「工作记录」展开后的思考具体项，默认折叠、点击开合。
 * 嵌套样式由 ProcessBlock 的 RunTimelineNestedScope 注入，单独渲染（回退）时自动还原成顶层竖轨；
 * 耗时实时跳动；被停止时（status incomplete）头部补「已停止」，让半截思考可辨认（修 B7）。
 * slot 沿用 run-timeline-reasoning，接住 paper.css 里思考正文的「页边批注」样式。
 */
export function ReasoningBlock({ group, children }: PropsWithChildren<{ group: ThreadGroupPart }>) {
  const running = group.status.type === 'running'
  const stopped = group.status.type === 'incomplete'

  const now = useTick(running)
  const startedAt = group.timing?.startedAt
  const endedAt = group.timing?.completedAt ?? (running ? now : undefined)
  const duration =
    startedAt === undefined || endedAt === undefined ? undefined : formatDuration(endedAt - startedAt)

  return (
    <RunTimelineBlock
      slot="run-timeline-reasoning"
      label={threadCopy.reasoning}
      meta={duration}
      icon={<BrainIcon aria-hidden className="size-3.5 shrink-0" />}
      running={running}
      trailing={stopped ? <StoppedMarker label={threadCopy.stoppedMarker} /> : undefined}
    >
      {children}
    </RunTimelineBlock>
  )
}
