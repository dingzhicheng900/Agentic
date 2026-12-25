import { ChevronLeftIcon, ChevronRightIcon } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'
import { commonCopy } from '@/shared/constants/copy'
import { paginationItems } from './pagination-model'

/**
 * 分页条：左侧「第 x–y 条，共 n 条」，右侧上一页 / 页码（远处的折成省略号）/ 下一页。
 * 当前页用墨底表示，与主题切换的选中态一致；上/下一页到头时禁用。
 */
export function Pagination({
  page,
  totalPages,
  total,
  pageSize,
  onPageChange,
  className,
}: {
  page: number
  /** 由调用方按 total 与 pageSize 算好传入；为 0 时只剩摘要 */
  totalPages: number
  total: number
  pageSize: number
  onPageChange: (page: number) => void
  className?: string
}) {
  const from = total === 0 ? 0 : (page - 1) * pageSize + 1
  const to = Math.min(page * pageSize, total)

  return (
    <nav
      aria-label={commonCopy.paginationLabel}
      className={cn('flex flex-wrap items-center justify-between gap-2', className)}
    >
      <span className="text-muted-foreground text-sm tabular-nums">
        {commonCopy.pageSummary(from, to, total)}
      </span>
      {totalPages > 1 && (
        <div className="flex items-center gap-0.5">
          <Button
            variant="ghost"
            size="icon-sm"
            className="pointer-coarse:size-10"
            aria-label={commonCopy.prevPage}
            title={commonCopy.prevPage}
            disabled={page <= 1}
            onClick={() => onPageChange(page - 1)}
          >
            <ChevronLeftIcon aria-hidden />
          </Button>
          {paginationItems(page, totalPages).map((item, index) =>
            item === 'ellipsis' ? (
              <span key={`gap-${index}`} className="text-muted-foreground px-1 text-sm">
                <span aria-hidden>…</span>
                <span className="sr-only">{commonCopy.skippedPages}</span>
              </span>
            ) : (
              <Button
                key={item}
                variant="ghost"
                size="icon-sm"
                className={cn(
                  'text-sm tabular-nums pointer-coarse:size-10',
                  item === page && 'bg-foreground text-background hover:bg-foreground hover:text-background',
                )}
                aria-current={item === page ? 'page' : undefined}
                aria-label={commonCopy.pageNumberLabel(item)}
                onClick={() => onPageChange(item)}
              >
                {item}
              </Button>
            ),
          )}
          <Button
            variant="ghost"
            size="icon-sm"
            className="pointer-coarse:size-10"
            aria-label={commonCopy.nextPage}
            title={commonCopy.nextPage}
            disabled={page >= totalPages}
            onClick={() => onPageChange(page + 1)}
          >
            <ChevronRightIcon aria-hidden />
          </Button>
        </div>
      )}
    </nav>
  )
}
