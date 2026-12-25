import { useSyncExternalStore, type ComponentProps } from 'react'
import ReactMarkdown from 'react-markdown'
import remarkGfm from 'remark-gfm'
import { A2uiSurface, MarkdownComponentContext } from '@a2ui/react'
import { BadgeCheckIcon, Loader2Icon, TriangleAlertIcon } from 'lucide-react'
import type { ThreadComponents } from '@/components/assistant-ui/elements/thread.aui'
import { useSessionA2ui } from '@/adapters/a2ui'
import { threadCopy } from '../copy'

type A2uiSurfacePartProps = ComponentProps<
  NonNullable<ThreadComponents['ToolFallback']>
>

/**
 * A2UI Text 组件里的 Markdown 接到项目排版：remark-gfm 与正文一致，元素类名复用
 * paper.css 的 aui-md-* 体系（标题宋体、行高 1.75 等），与线程正文视觉统一。
 */
function A2uiMarkdown({ markdown }: { markdown: string }) {
  return (
    <div className="aui-md">
      <ReactMarkdown
        remarkPlugins={[remarkGfm]}
        components={{
          p: ({ children }) => <p className="aui-md-p my-2 leading-relaxed first:mt-0 last:mb-0">{children}</p>,
          h1: ({ children }) => <h1 className="aui-md-h1 mt-3 mb-1.5 text-lg first:mt-0">{children}</h1>,
          h2: ({ children }) => <h2 className="aui-md-h2 mt-3 mb-1.5 text-base first:mt-0">{children}</h2>,
          h3: ({ children }) => <h3 className="aui-md-h3 mt-2 mb-1 first:mt-0">{children}</h3>,
          ul: ({ children }) => <ul className="aui-md-ul marker:text-muted-foreground my-2 ms-5 list-disc">{children}</ul>,
          ol: ({ children }) => <ol className="aui-md-ol marker:text-muted-foreground my-2 ms-5 list-decimal">{children}</ol>,
          li: ({ children }) => <li className="aui-md-li leading-relaxed">{children}</li>,
          a: ({ children, href }) => (
            <a className="aui-md-a text-primary hover:text-primary/80 underline underline-offset-2" href={href}>
              {children}
            </a>
          ),
          blockquote: ({ children }) => (
            <blockquote className="aui-md-blockquote border-muted-foreground/30 text-muted-foreground my-2 border-s-2 ps-3">
              {children}
            </blockquote>
          ),
          strong: ({ children }) => <strong className="aui-md-strong font-semibold">{children}</strong>,
          code: ({ children, className }) => (
            <code className={cnCode(className)}>{children}</code>
          ),
          pre: ({ children }) => (
            <pre className="border-line bg-background/70 my-2 overflow-x-auto rounded-md border p-2 font-mono text-xs leading-relaxed">
              {children}
            </pre>
          ),
        }}
      >
        {markdown}
      </ReactMarkdown>
    </div>
  )
}

/** 行内代码沿用 registry 的等宽样式；语言标注类（language-xxx）原样带上 */
function cnCode(className: string | undefined): string {
  return ['aui-md-inline-code', 'bg-muted', 'rounded', 'px-1', 'py-0.5', 'font-mono', 'text-[0.85em]', className]
    .filter(Boolean)
    .join(' ')
}

/**
 * A2UI 画面的挂载组件：注册为 ask_user / render_a2ui 两个后端工具的 render（display: standalone），
 * 渲染在「工作记录」折叠组之外、产生它的那次工具调用位置上。
 * 三态：有记录渲染官方 <A2uiSurface>；工具进行中显示准备中；已结束无记录（后端校验没过）不渲染；
 * 渲染器报错显示「未能显示」，不会一直占位。
 */
export function A2uiSurfacePart(props: A2uiSurfacePartProps) {
  const { toolCallId, status } = props
  const sessionA2ui = useSessionA2ui()
  const record = useSyncExternalStore(
    sessionA2ui.subscribe,
    () => sessionA2ui.recordOf(toolCallId),
    () => sessionA2ui.recordOf(toolCallId),
  )
  const error = useSyncExternalStore(
    sessionA2ui.subscribe,
    () => sessionA2ui.errorOf(toolCallId),
    () => sessionA2ui.errorOf(toolCallId),
  )
  // 已提交（用户点过带 action 的按钮）：实时点按即记（session-a2ui 的动作回调），
  // 刷新后由 replay 从用户操作消息播种。提交后画面只读，所选值由 updateDataModel 回填
  const submitted = useSyncExternalStore(
    sessionA2ui.subscribe,
    () => (record ? sessionA2ui.submittedOf(record.surfaceId) : undefined),
    () => (record ? sessionA2ui.submittedOf(record.surfaceId) : undefined),
  )

  // 已结束但没有记录：后端校验没过、没插快照。模型重试成功后画面自然出现在新的那次调用上
  if (!record) {
    if (status.type === 'running' || status.type === 'requires-action') {
      return (
        <div
          data-slot="a2ui-surface-preparing"
          className="text-muted-foreground flex items-center gap-1.5 py-1.5 text-sm"
        >
          <Loader2Icon aria-hidden className="text-ochre size-3.5 shrink-0 animate-spin motion-reduce:animate-none" />
          {threadCopy.a2uiPreparing}
        </div>
      )
    }
    return null
  }

  // 渲染器报错：记到对应画面显示「未能显示」，不一直占位
  const surface = sessionA2ui.surfaceOf(toolCallId)
  if (error || !surface) {
    return (
      <div
        data-slot="a2ui-surface-failed"
        className="border-line bg-raised text-muted-foreground flex items-center gap-1.5 rounded-md border border-dashed px-3 py-2 text-sm"
      >
        <TriangleAlertIcon aria-hidden className="text-destructive size-3.5 shrink-0" />
        {threadCopy.a2uiRenderFailed}
      </div>
    )
  }

  return (
    // 卡片外框、内部排版与已提交态的样式都在 app/theme/a2ui.css，这里只给 data-slot 挂钩。
    // A2UI Text 的 Markdown 走项目排版（与正文一致）。
    // 已提交：正文区 inert 挡掉指针与键盘焦点（表单控件只写本地数据模型，锁交互即可）。
    // inert 只包正文区，不包状态条——inert 子树对读屏不可见，状态条放在它外面才读得到
    <div data-slot="a2ui-surface" data-submitted={submitted ? '' : undefined}>
      <div
        data-slot="a2ui-surface-body"
        inert={submitted ? true : undefined}
        className={submitted ? 'pointer-events-none select-none' : undefined}
      >
        <MarkdownComponentContext.Provider value={A2uiMarkdown}>
          <A2uiSurface surface={surface} />
        </MarkdownComponentContext.Provider>
      </div>
      {submitted && (
        <div data-slot="a2ui-surface-status">
          <BadgeCheckIcon aria-hidden className="size-3.5 shrink-0" />
          {threadCopy.a2uiSubmitted}
        </div>
      )}
    </div>
  )
}
