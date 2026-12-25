import type { ReactNode } from 'react'
import { cn } from '@/lib/utils'

/**
 * 空状态 / 错误态共用的竖排视图：图标 + 标题 + 说明 + 动作。图标与文字一起表意，不只靠颜色。
 * 文案由调用方传入（shared 不放业务文案）；错误态用 role=alert，空态用 role=status。
 * 例：<StateView tone="error" icon={<CircleAlertIcon className="text-destructive" />} title="加载失败" action={<Button>重试</Button>} />
 */
export function StateView({
  icon,
  title,
  description,
  action,
  tone,
  className,
}: {
  /** 自带 aria-hidden；颜色由调用方给（错误态给删除红） */
  icon: ReactNode
  title: string
  description?: string
  /** 动作区，例如「重试」「清除筛选」 */
  action?: ReactNode
  tone: 'empty' | 'error'
  className?: string
}) {
  return (
    <div
      role={tone === 'error' ? 'alert' : 'status'}
      className={cn(
        'flex flex-col items-center justify-center gap-2 px-4 py-8 text-center',
        className,
      )}
    >
      <span className="text-muted-foreground [&>svg]:size-6">{icon}</span>
      <p className="text-sm font-medium">{title}</p>
      {description && (
        <p className="text-muted-foreground max-w-sm text-sm">{description}</p>
      )}
      {action && <div className="mt-1 flex flex-wrap items-center justify-center gap-2">{action}</div>}
    </div>
  )
}
