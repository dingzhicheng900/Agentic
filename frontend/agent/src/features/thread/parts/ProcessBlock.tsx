import type { PropsWithChildren } from 'react'
import { useAuiState } from '@assistant-ui/react'
import { NotebookPenIcon } from 'lucide-react'
import type { ThreadGroupPart } from '@/components/assistant-ui/elements/thread.aui'
import { formatDuration } from '@/shared/lib/format'
import { threadCopy } from '../copy'
import { RunTimelineBlock, RunTimelineNestedScope } from './RunTimeline'
import { useTick } from './use-tick'
import { StoppedMarker } from './StoppedMarker'

/**
 * components.ChainOfThought：整段非正文过程（思考 + 工具调用）收成「工作记录」一行，默认折叠。
 * 展开后里面是思考过程 / 工具调用等具体项，各自再点开（RunTimelineNestedScope 注入嵌套样式）；
 * 生成中的动静由外部状态文字与本行头部承担——赭石圆点、实时跳动的总耗时。
 * A2UI 画面等 standalone 部件不在 chainOfThought 分组里，不随这里折叠。
 */
export function ProcessBlock({ group, children }: PropsWithChildren<{ group: ThreadGroupPart }>) {
  const running = group.status.type === 'running'
  const stopped = group.status.type === 'incomplete'

  const now = useTick(running)
  const startedAt = group.timing?.startedAt
  const endedAt = group.timing?.completedAt ?? (running ? now : undefined)
  const duration =
    startedAt === undefined || endedAt === undefined ? undefined : formatDuration(endedAt - startedAt)

  // GroupPart.counts 只按状态计数，工具/思考的件数要从分组成员的 part 类型里数；
  // 返回基本类型，流式期间的高频 state 更新不会引起多余重渲染
  const toolCount = useAuiState((s) => {
    let count = 0
    for (const index of group.indices) if (s.message.parts[index]?.type === 'tool-call') count++
    return count
  })

  const meta = [toolCount > 0 ? threadCopy.toolCount(toolCount) : undefined, duration]
    .filter(Boolean)
    .join(' · ')

  return (
    <RunTimelineBlock
      label={threadCopy.workLog}
      meta={meta || undefined}
      icon={<NotebookPenIcon aria-hidden className="size-3.5 shrink-0" />}
      hint={threadCopy.workLogHint}
      running={running}
      trailing={stopped ? <StoppedMarker label={threadCopy.stoppedMarker} /> : undefined}
    >
      <RunTimelineNestedScope>{children}</RunTimelineNestedScope>
    </RunTimelineBlock>
  )
}
