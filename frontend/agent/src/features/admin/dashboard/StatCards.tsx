import {
  ArrowDownRightIcon,
  ArrowUpRightIcon,
  CircleAlertIcon,
  InfoIcon,
  MinusIcon,
} from 'lucide-react'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardTitle } from '@/components/ui/card'
import { Skeleton } from '@/components/ui/skeleton'
import {
  Tooltip,
  TooltipContent,
  TooltipProvider,
  TooltipTrigger,
} from '@/components/ui/tooltip'
import { cn } from '@/lib/utils'
import { commonCopy } from '@/shared/constants/copy'
import { formatCount, formatSignedPercent } from '@/shared/lib/format'
import { StateView } from '@/shared/ui/StateView'
import { adminCopy } from '../copy'
import type { TrendOverview } from '../model/types'
import { PanelError } from './DashboardPanel'

/** 指标卡的外层网格：窄屏一列，中屏两列，宽屏四列 */
export const STAT_GRID_CLASS = 'grid gap-4 sm:grid-cols-2 xl:grid-cols-4'

type Metric = {
  label: string
  /** 口径说明，悬浮在信息图标上 */
  hint: string
  value: number
  previous: number
}

function toMetrics({ totals, previous }: TrendOverview): Metric[] {
  return [
    { label: adminCopy.kpiSessions, hint: adminCopy.kpiSessionsHint, value: totals.sessions, previous: previous.sessions },
    { label: adminCopy.kpiMessages, hint: adminCopy.kpiMessagesHint, value: totals.messages, previous: previous.messages },
    { label: adminCopy.kpiActiveUsers, hint: adminCopy.kpiActiveUsersHint, value: totals.activeUsers, previous: previous.activeUsers },
    { label: adminCopy.kpiToolCalls, hint: adminCopy.kpiToolCallsHint, value: totals.toolCalls, previous: previous.toolCalls },
  ]
}

/**
 * 四张指标卡：对话数 / 消息数 / 活跃用户 / 工具调用，各带与上一周期的比较。
 * 刷新时保留旧数字并降低不透明度，刷新失败在网格上方挂一条可重试的错误条。
 */
export function StatCards({
  overview,
  loading,
  error,
  onRetry,
}: {
  overview: TrendOverview | null
  loading: boolean
  error: string | null
  onRetry: () => void
}) {
  if (!overview) {
    if (!loading && error) {
      return (
        <div className={STAT_GRID_CLASS}>
          <Card className="sm:col-span-2 xl:col-span-4">
            <CardContent>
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
            </CardContent>
          </Card>
        </div>
      )
    }
    return <StatCardsSkeleton />
  }

  return (
    <>
      {error && <PanelError message={error} onRetry={onRetry} />}
      <div
        aria-busy={loading || undefined}
        className={cn(
          STAT_GRID_CLASS,
          loading && 'opacity-60 transition-opacity motion-reduce:transition-none',
        )}
      >
        {toMetrics(overview).map((metric) => (
          <StatCard key={metric.label} {...metric} />
        ))}
      </div>
    </>
  )
}

function StatCard({ label, hint, value, previous }: Metric) {
  return (
    <Card className="py-4">
      <CardContent className="flex flex-col gap-2">
        <div className="flex items-center gap-0.5">
          <CardTitle className="text-muted-foreground text-sm font-normal">{label}</CardTitle>
          <InfoTip text={hint} />
        </div>
        <p className="font-serif text-2xl font-semibold tabular-nums">{formatCount(value)}</p>
        <Change current={value} previous={previous} />
      </CardContent>
    </Card>
  )
}

/** 与上一周期的比较：箭头图标 + 带符号的百分比，不只靠颜色表达涨跌 */
function Change({ current, previous }: { current: number; previous: number }) {
  if (previous === 0) {
    return <p className="text-muted-foreground text-xs">{adminCopy.noBaseline}</p>
  }
  const ratio = (current - previous) / previous
  const flat = Math.abs(ratio) < 0.0005
  const DirectionIcon = flat ? MinusIcon : ratio > 0 ? ArrowUpRightIcon : ArrowDownRightIcon
  return (
    <p className="text-muted-foreground flex items-center gap-1 text-xs">
      <DirectionIcon aria-hidden className="size-3.5 shrink-0" />
      <span className="text-foreground font-medium tabular-nums">
        {flat ? adminCopy.changeFlat : formatSignedPercent(ratio)}
      </span>
      {!flat && <span>{adminCopy.compareLabel}</span>}
    </p>
  )
}

/** 指标口径说明：图标按钮，悬浮或聚焦时显示 */
function InfoTip({ text }: { text: string }) {
  return (
    <TooltipProvider delayDuration={0}>
      <Tooltip>
        <TooltipTrigger asChild>
          <Button
            variant="ghost"
            size="icon-xs"
            className="text-muted-foreground size-5 pointer-coarse:size-10"
            aria-label={text}
          >
            <InfoIcon aria-hidden />
          </Button>
        </TooltipTrigger>
        <TooltipContent side="top" className="max-w-xs">
          {text}
        </TooltipContent>
      </Tooltip>
    </TooltipProvider>
  )
}

/** 指标卡的骨架：四张卡片各留出标签 / 数值 / 比较三行的位置 */
export function StatCardsSkeleton() {
  return (
    <div className={STAT_GRID_CLASS}>
      {[0, 1, 2, 3].map((item) => (
        <Card key={item} className="py-4">
          <CardContent className="flex flex-col gap-3">
            <Skeleton className="h-4 w-20 rounded motion-reduce:animate-none" />
            <Skeleton className="h-8 w-28 rounded motion-reduce:animate-none" />
            <Skeleton className="h-4 w-32 rounded motion-reduce:animate-none" />
          </CardContent>
        </Card>
      ))}
    </div>
  )
}
