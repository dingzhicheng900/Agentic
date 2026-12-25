import { Skeleton } from '@/components/ui/skeleton'
import { adminCopy } from '../copy'
import { StatCardsSkeleton } from './StatCards'

/** 面板骨架：标题一行 + 若干列表行 */
function PanelSkeleton({ rows = 5, className }: { rows?: number; className?: string }) {
  return (
    <div aria-hidden="true" className={className}>
      <Skeleton className="mb-4 h-5 w-28 rounded motion-reduce:animate-none" />
      <div className="flex flex-col gap-4">
        {Array.from({ length: rows }, (_, index) => (
          <Skeleton key={index} className="h-6 w-full rounded motion-reduce:animate-none" />
        ))}
      </div>
    </div>
  )
}

/** 仪表盘整页骨架：与页面同一版式，页面 chunk 加载时顶替内容 */
export function DashboardSkeleton() {
  return (
    <div
      role="status"
      aria-busy="true"
      className="mx-auto flex w-full max-w-[88rem] flex-col gap-4 px-4 py-6 md:px-6"
    >
      <span className="sr-only">{adminCopy.loading}</span>
      <Skeleton className="h-9 w-48 rounded-lg motion-reduce:animate-none" />
      <StatCardsSkeleton />
      <div className="grid gap-4 xl:grid-cols-3">
        <PanelSkeleton className="xl:col-span-2" rows={7} />
        <PanelSkeleton rows={7} />
      </div>
      <PanelSkeleton rows={9} />
      <div className="grid gap-4 lg:grid-cols-2">
        <PanelSkeleton rows={5} />
        <PanelSkeleton rows={4} />
      </div>
    </div>
  )
}
