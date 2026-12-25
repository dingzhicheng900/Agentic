import { Skeleton } from '@/components/ui/skeleton'
import { commonCopy } from '@/shared/constants/copy'
import { shellColumnClass, shellRootClass } from '@/shared/constants/layout'

/** 管理后台 chunk 加载期间的骨架：侧栏 + 顶栏 + 指标卡与面板，与后台页面同一版式 */
export function AdminSkeleton() {
  return (
    <div role="status" aria-busy="true" className={shellRootClass}>
      <span className="sr-only">{commonCopy.loading}</span>
      <div aria-hidden="true" className="bg-sidebar w-60 shrink-0 border-r" />
      <div className={shellColumnClass}>
        <div aria-hidden="true" className="h-11 shrink-0 border-b" />
        <div aria-hidden="true" className="flex flex-1 flex-col gap-4 p-6">
          <Skeleton className="h-9 w-48 rounded-lg motion-reduce:animate-none" />
          <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
            {[0, 1, 2, 3].map((item) => (
              <Skeleton key={item} className="h-28 rounded-xl motion-reduce:animate-none" />
            ))}
          </div>
          <Skeleton className="h-72 rounded-xl motion-reduce:animate-none" />
          <Skeleton className="h-56 rounded-xl motion-reduce:animate-none" />
        </div>
      </div>
    </div>
  )
}
