import { useAuiState } from '@assistant-ui/react'
import { describeTool } from '@/adapters/agui'
import { threadCopy } from '../copy'

/**
 * components.Indicator：生成中的一行状态文字（修 B6）。
 * aria-live="polite" 只在阶段切换时播报一次，不播报 token（修 D5，否则读屏会吵）。
 * 依赖 registry 的 GroupedParts 用 indicator="always"（已登记在 LOCAL_CHANGES.md），
 * 默认的 "no-text" 在正文流式阶段不会渲染这个插槽。
 */
export function RunStatusText() {
  // indicator 插槽只在消息运行期间被渲染，所以这里不再判 isRunning：
  // 实测该字段在 AG-UI runtime 的 state 切片里可能仍为 false，判了会导致状态文字整段不出来
  const text = useAuiState((state) => {
    const message = state.thread.messages[state.thread.messages.length - 1]
    const parts = message && message.role === 'assistant' ? message.content : []
    const last = parts[parts.length - 1]
    if (!last) return threadCopy.statusConnecting
    switch (last.type) {
      case 'reasoning':
        return threadCopy.statusThinking
      case 'tool-call':
        return threadCopy.statusCallingTool(describeTool(last.toolName).label)
      default:
        return threadCopy.statusGenerating
    }
  })

  if (!text) return null

  return (
    <p
      role="status"
      aria-live="polite"
      data-slot="run-status-text"
      className="text-ochre-ink shimmer px-2 py-1 text-xs motion-reduce:animate-none"
    >
      {text}
    </p>
  )
}
