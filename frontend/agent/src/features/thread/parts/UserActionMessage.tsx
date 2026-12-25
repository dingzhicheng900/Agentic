import { MessagePrimitive, type TextMessagePartComponent } from '@assistant-ui/react'
import { MousePointerClickIcon } from 'lucide-react'
import { threadCopy } from '../copy'

/** 摘要正文按纯文本渲染（content 是系统生成的单行摘要，不需要 Markdown） */
const ActionText: TextMessagePartComponent = ({ text }) => (
  <span className="min-w-0 wrap-break-word">{text}</span>
)

/**
 * 用户操作消息（messages.kind=user_action）的系统操作条：A2UI 界面卡片动作的展示层记录。
 * 不是用户手打的气泡——紧凑弱化条、右对齐（用户侧操作），content 是动作摘要
 * 「已通过界面卡片提交（动作名）：k=v、k=v」。分派见 registry thread.aui 的 ThreadMessage
 * （按 metadata.custom.kind 命中，经 ThreadComponents.UserActionMessage 插槽接进来）。
 */
export function UserActionMessage() {
  return (
    <MessagePrimitive.Root
      data-slot="user-action-message-root"
      className="fade-in slide-in-from-bottom-1 animate-in flex w-full justify-end px-2 duration-150"
      data-role="user"
    >
      <div
        data-slot="user-action-message"
        className="border-line bg-muted/60 text-muted-foreground inline-flex max-w-full items-center gap-2 rounded-md border px-2.5 py-1 text-xs"
      >
        <MousePointerClickIcon aria-hidden className="size-3.5 shrink-0" />
        <span className="shrink-0 font-medium">{threadCopy.userActionLabel}</span>
        <MessagePrimitive.Parts components={{ Text: ActionText }} />
      </div>
    </MessagePrimitive.Root>
  )
}
