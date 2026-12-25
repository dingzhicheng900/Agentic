import { useState } from 'react'
import { Badge } from '@/components/ui/badge'
import { Skeleton } from '@/components/ui/skeleton'
import { useAsyncResource } from '@/shared/hooks/use-async-resource'
import { startOfLocalDay } from '@/shared/lib/format'
import { SegmentedControl, type SegmentedOption } from '@/shared/ui/SegmentedControl'
import { adminCopy } from '../copy'
import { adminApi } from '../model/mock-api'
import { presetRange, toDateInput } from '../model/range'
import type { DateRange, RangePreset } from '../model/types'
import { CustomRangeForm } from './CustomRangeForm'
import { DashboardPanel } from './DashboardPanel'
import { RecentSessions } from './RecentSessions'
import { RecentUsers } from './RecentUsers'
import { ServiceStatus } from './ServiceStatus'
import { StatCards } from './StatCards'
import { ToolUsageRanking } from './ToolUsageRanking'
import { TrendChart } from './TrendChart'

type RangeChoice = RangePreset | 'custom'

const RANGE_OPTIONS: readonly SegmentedOption<RangeChoice>[] = [
  { value: '7d', label: adminCopy.range7d },
  { value: '14d', label: adminCopy.range14d },
  { value: '30d', label: adminCopy.range30d },
  { value: 'custom', label: adminCopy.rangeCustom },
]

type RangeSelection = {
  choice: RangeChoice
  /** 真正生效的范围：预设随选项立即生效，自定义要等表单里点「应用」 */
  range: DateRange
}

/**
 * 仪表盘：页头（时间范围）→ 指标卡 → 趋势图 + 工具排行 → 最近会话 → 最近注册用户 + 服务状态。
 * 每个面板是独立的加载单元（各自请求、各自失败），共用同一个时间范围。
 */
export function DashboardPage() {
  const [selection, setSelection] = useState<RangeSelection>(() => ({
    choice: '7d',
    range: presetRange('7d'),
  }))
  const { range } = selection
  // 趋势图里「今天」那一天的标识：范围不含今天时不会有任何一根被标成进行中。组件存活期间只算一次
  const [today] = useState(() => startOfLocalDay(Date.now()))

  const trend = useAsyncResource(() => adminApi.trend(range), [range.start, range.end])
  const toolUsage = useAsyncResource(() => adminApi.toolUsage(range), [range.start, range.end])
  const users = useAsyncResource(() => adminApi.recentUsers(5), [])
  const services = useAsyncResource(() => adminApi.serviceStatus(), [])

  function onRangeChoiceChange(choice: RangeChoice) {
    setSelection((current) => ({
      choice,
      // 切到「自定义」时先沿用当前范围，等用户在表单里改了再应用；预设范围立即生效
      range: choice === 'custom' ? current.range : presetRange(choice),
    }))
  }

  return (
    <div className="mx-auto flex w-full max-w-[88rem] flex-col gap-4 px-4 py-6 md:px-6">
      <header className="flex flex-wrap items-start justify-between gap-x-6 gap-y-3">
        <div className="flex min-w-0 flex-col gap-1">
          <div className="flex flex-wrap items-center gap-2">
            <h1 className="font-serif text-xl font-semibold tracking-tight">
              {adminCopy.dashboardTitle}
            </h1>
            <Badge variant="outline" className="text-muted-foreground">
              {adminCopy.demoBadge}
            </Badge>
          </div>
          <p className="text-muted-foreground text-sm">{adminCopy.dashboardDescription}</p>
        </div>
        <SegmentedControl
          aria-label={adminCopy.rangeLabel}
          options={RANGE_OPTIONS}
          value={selection.choice}
          onChange={onRangeChoiceChange}
          className="w-full sm:w-auto"
        />
      </header>

      {selection.choice === 'custom' && (
        <CustomRangeForm
          draft={{ start: toDateInput(range.start), end: toDateInput(range.end) }}
          onApply={(next) => setSelection((current) => ({ ...current, range: next }))}
          onClear={() => setSelection({ choice: '7d', range: presetRange('7d') })}
        />
      )}

      <StatCards
        overview={trend.data}
        loading={trend.loading}
        error={trend.error}
        onRetry={trend.reload}
      />

      <div className="grid gap-4 xl:grid-cols-3">
        <DashboardPanel
          className="xl:col-span-2"
          title={adminCopy.trendTitle}
          description={adminCopy.trendDescription}
          loading={trend.loading}
          error={trend.error}
          hasData={trend.data !== null}
          onRetry={trend.reload}
          skeleton={<Skeleton className="h-64 w-full rounded-lg motion-reduce:animate-none" />}
        >
          {trend.data && <TrendChart points={trend.data.points} today={today} />}
        </DashboardPanel>
        <DashboardPanel
          title={adminCopy.toolRankTitle}
          description={adminCopy.toolRankDescription}
          loading={toolUsage.loading}
          error={toolUsage.error}
          hasData={toolUsage.data !== null}
          onRetry={toolUsage.reload}
          skeleton={<RankingSkeleton rows={8} />}
        >
          {toolUsage.data && <ToolUsageRanking items={toolUsage.data} />}
        </DashboardPanel>
      </div>

      <RecentSessions />

      <div className="grid gap-4 lg:grid-cols-2">
        <DashboardPanel
          title={adminCopy.usersTitle}
          loading={users.loading}
          error={users.error}
          hasData={users.data !== null}
          onRetry={users.reload}
          skeleton={<RankingSkeleton rows={5} />}
        >
          {users.data && <RecentUsers users={users.data} />}
        </DashboardPanel>
        <DashboardPanel
          title={adminCopy.serviceTitle}
          description={adminCopy.serviceDescription}
          loading={services.loading}
          error={services.error}
          hasData={services.data !== null}
          onRetry={services.reload}
          skeleton={<RankingSkeleton rows={4} />}
        >
          {services.data && <ServiceStatus services={services.data} />}
        </DashboardPanel>
      </div>
    </div>
  )
}

/** 列表类面板的骨架：若干行「短条 + 长条」 */
function RankingSkeleton({ rows }: { rows: number }) {
  return (
    <div aria-hidden="true" className="flex flex-col gap-4">
      {Array.from({ length: rows }, (_, index) => (
        <Skeleton key={index} className="h-8 w-full rounded motion-reduce:animate-none" />
      ))}
    </div>
  )
}
