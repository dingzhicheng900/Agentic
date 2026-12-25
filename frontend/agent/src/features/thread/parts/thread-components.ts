import type { ThreadComponents } from '@/components/assistant-ui/elements/thread.aui'
import { ProcessBlock } from './ProcessBlock'
import { ReasoningBlock } from './ReasoningBlock'
import { RunStatusText } from './RunStatusText'
import { ToolCallRow } from './ToolCallRow'
import { ToolGroupBlock } from './ToolGroupBlock'
import { UserActionMessage } from './UserActionMessage'

/**
 * 通过 registry `Thread` 的 components prop 注入自研实现，不改 registry 文件（例外两处：
 * ChainOfThought 插槽见 LOCAL_CHANGES.md 第八节、UserActionMessage 插槽见第九节）：整段过程收成
 * 「工作记录」一行（默认折叠）、思考块与工具组收成嵌套具体项、工具行中文化、生成中状态文字、
 * 用户操作消息（界面卡片动作）的系统操作条。
 * 回退方式：把它换成 `{}` 就完全回到 registry 默认渲染。
 */
export const threadComponents: ThreadComponents = {
  ChainOfThought: ProcessBlock,
  Indicator: RunStatusText,
  ToolFallback: ToolCallRow,
  ToolGroup: ToolGroupBlock,
  ReasoningGroup: ReasoningBlock,
  UserActionMessage,
}
