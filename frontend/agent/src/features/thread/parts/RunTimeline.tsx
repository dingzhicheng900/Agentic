import {
  createContext,
  useContext,
  useState,
  type PropsWithChildren,
  type ReactNode,
} from 'react'
import { ChevronRightIcon } from 'lucide-react'
import { cn } from '@/lib/utils'

/** 外层过程块展开后，子树里的过程块退为嵌套子项：无底色、竖线变淡、圆点缩小。由 RunTimelineNestedScope 提供 */
const NestedRunTimelineContext = createContext(false)

/** 标记其子树里的过程块为嵌套子项（ProcessBlock 展开后的思考/工具项走这里）；无人提供时过程块按顶层竖轨渲染 */
export function RunTimelineNestedScope({ children }: PropsWithChildren) {
  return <NestedRunTimelineContext.Provider value>{children}</NestedRunTimelineContext.Provider>
}

export type RunTimelineBlockProps = {
  label: ReactNode
  /** 右侧信息，一般是耗时；用 tabular-nums 对齐 */
  meta?: ReactNode
  /** 触发行用的图标 */
  icon?: ReactNode
  /** 悬浮说明（例如「刷新后仍会保留」） */
  hint?: string
  running?: boolean
  /** 头部右侧的补充内容（例如「已停止」标记） */
  trailing?: ReactNode
  /** 覆写根元素 data-slot：ReasoningBlock 用 run-timeline-reasoning 接 paper.css 的批注样式 */
  slot?: string
  children?: ReactNode
}

/**
 * 过程块两级折叠共用的竖线时间轴容器：左侧 2px 竖线 + 过程底色，头部可折叠。
 * 顶层是外层「工作记录」（整段过程默认收起，RunTimelineNestedScope 注入嵌套态），
 * 嵌套层是思考/工具具体项，默认各自收起、点击开合，不做任何自动开合；
 * 生成中的动静由头部自答——赭石圆点、实时跳动的耗时和外部的状态文字。
 * 折叠状态是组件本地 state，随消息生命周期，每条消息一份。
 */
export function RunTimelineBlock({
  label,
  meta,
  icon,
  hint,
  running = false,
  trailing,
  slot,
  children,
}: RunTimelineBlockProps) {
  const collapsible = children !== undefined
  const nested = useContext(NestedRunTimelineContext)
  const [open, setOpen] = useState(false)

  const toggle = () => {
    if (!collapsible) return
    setOpen((value) => !value)
  }

  const rowClass =
    'text-muted-foreground flex min-h-7 w-full items-center gap-1.5 rounded text-start text-[length:var(--type-sm)] leading-[var(--leading-sm)] pointer-coarse:min-h-10'

  return (
    <div
      data-slot={slot ?? 'run-timeline-block'}
      aria-busy={running || undefined}
      className={cn(
        'relative border-s-2 ps-3',
        nested ? 'border-rail/70 py-0.5' : 'border-rail bg-trace py-1',
      )}
    >
      {/* 竖线上的圆点：进行中赭石，跑完退回中性；顶层用过程底色垫一圈，像串在线上的珠子 */}
      <span
        aria-hidden
        className={cn(
          'absolute -start-[4px] rounded-full',
          nested ? 'top-3 size-1' : 'top-[15px] size-1.5 ring-2 ring-trace',
          running ? 'bg-ochre' : 'bg-rail',
        )}
      />
      {collapsible ? (
        <button
          type="button"
          onClick={toggle}
          aria-expanded={open}
          title={hint}
          className={cn(rowClass, 'hover:text-foreground')}
        >
          {icon}
          <span className="font-medium">{label}</span>
          {meta && <span className="tabular-nums opacity-80">{meta}</span>}
          {trailing}
          <ChevronRightIcon
            aria-hidden
            className={cn('ms-auto size-3.5 shrink-0 transition-transform', open && 'rotate-90')}
          />
        </button>
      ) : (
        <div title={hint} className={rowClass}>
          {icon}
          <span className="font-medium">{label}</span>
          {meta && <span className="tabular-nums opacity-80">{meta}</span>}
          {trailing}
        </div>
      )}
      {collapsible && open && <div className="pb-1 text-xs">{children}</div>}
    </div>
  )
}
