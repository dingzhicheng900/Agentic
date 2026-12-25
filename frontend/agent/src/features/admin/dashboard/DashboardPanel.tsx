import type { ReactNode } from 'react'
import { CircleAlertIcon } from 'lucide-react'
import { Button } from '@/components/ui/button'
import {
  Card,
  CardAction,
  CardContent,
  CardDescription,
  CardFooter,
  CardHeader,
  CardTitle,
} from '@/components/ui/card'
import { cn } from '@/lib/utils'
import { commonCopy } from '@/shared/constants/copy'
import { StateView } from '@/shared/ui/StateView'
import { adminCopy } from '../copy'

/**
 * 仪表盘面板外壳：标题 / 说明 / 操作区 + 内容四态。
 * 还没有数据时——加载中出骨架，失败出「错误 + 重试」；
 * 已有数据时——刷新中降低不透明度并保留旧内容，刷新失败在顶部挂一条可重试的错误条。
 * 空数据由各面板自己表达（只有它知道「空」意味着什么、该给什么动作）。
 */
export function DashboardPanel({
  title,
  description,
  actions,
  toolbar,
  footer,
  loading,
  error,
  hasData,
  onRetry,
  skeleton,
  className,
  contentClassName,
  children,
}: {
  title?: string
  description?: string
  /** 标题右侧的操作区 */
  actions?: ReactNode
  /** 标题之下、内容之上的整行（搜索、筛选一类） */
  toolbar?: ReactNode
  /** 内容之下的整行（分页一类） */
  footer?: ReactNode
  loading: boolean
  error: string | null
  /** 是否已有可显示的数据：决定出骨架 / 错误页，还是出内容 */
  hasData: boolean
  onRetry: () => void
  /** 首次加载时顶替内容的骨架 */
  skeleton: ReactNode
  className?: string
  contentClassName?: string
  children?: ReactNode
}) {
  return (
    <Card className={cn('gap-3', className)}>
      {(title || actions) && (
        <CardHeader>
          {title && <CardTitle className="font-serif text-lg font-semibold">{title}</CardTitle>}
          {description && <CardDescription>{description}</CardDescription>}
          {actions && <CardAction>{actions}</CardAction>}
        </CardHeader>
      )}
      {hasData && toolbar && <CardContent className="flex flex-col gap-3">{toolbar}</CardContent>}
      <CardContent className={contentClassName}>
        {!hasData ? (
          loading ? (
            <div role="status" aria-busy="true" className="flex flex-col gap-3">
              <span className="sr-only">{adminCopy.loading}</span>
              {skeleton}
            </div>
          ) : error ? (
            <StateView
              tone="error"
              icon={<CircleAlertIcon className="text-destructive" />}
              title={error}
              action={
                <Button variant="outline" size="sm" onClick={onRetry}>
                  {commonCopy.retry}
                </Button>
              }
            />
          ) : null
        ) : (
          <>
            {error && <PanelError message={error} onRetry={onRetry} />}
            <div
              aria-busy={loading || undefined}
              className={cn(loading && 'opacity-60 transition-opacity motion-reduce:transition-none')}
            >
              {children}
            </div>
          </>
        )}
      </CardContent>
      {hasData && footer && <CardFooter>{footer}</CardFooter>}
    </Card>
  )
}

/** 保留旧数据时的错误条：图标 + 文案 + 重试，样式同会话列表的错误条 */
export function PanelError({ message, onRetry }: { message: string; onRetry: () => void }) {
  return (
    <div role="alert" className="text-destructive mb-3 flex items-start gap-1.5 text-xs">
      <CircleAlertIcon aria-hidden className="mt-px size-3.5 shrink-0" />
      <span className="min-w-0 flex-1">{message}</span>
      <button
        type="button"
        className="shrink-0 underline pointer-coarse:min-h-10"
        onClick={onRetry}
      >
        {commonCopy.retry}
      </button>
    </div>
  )
}
