import { Skeleton } from '@/components/ui/skeleton'
import { commonCopy } from '@/shared/constants/copy'

/**
 * 路由懒加载期间的骨架屏（修 C6）：会话线程那块 chunk 约 1.1 MB，
 * 用与 registry `ThreadHistorySkeleton` 一致的骨架条，别让用户盯着「正在加载…」纯文字。
 */
export function AppSkeleton() {
  return (
    <div
      role="status"
      aria-busy="true"
      className="animate-in fade-in fill-mode-both flex flex-1 flex-col gap-y-6 px-4 py-6 [animation-delay:150ms] [animation-duration:200ms]"
    >
      <span className="sr-only">{commonCopy.loading}</span>
      <Skeleton className="ms-auto h-9 w-2/5 rounded-xl motion-reduce:animate-none" />
      <div className="flex flex-col gap-y-2">
        <Skeleton className="h-4 w-11/12 motion-reduce:animate-none" />
        <Skeleton className="h-4 w-4/5 motion-reduce:animate-none" />
        <Skeleton className="h-4 w-3/5 motion-reduce:animate-none" />
      </div>
      <Skeleton className="h-9 w-3/5 rounded-xl motion-reduce:animate-none" />
    </div>
  )
}
