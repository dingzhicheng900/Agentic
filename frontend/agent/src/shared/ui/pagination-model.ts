/** 页码序列里的一项：数字是页码，ellipsis 表示被折叠的若干页 */
export type PageItem = number | 'ellipsis'

/**
 * 页码序列：首末页常驻，当前页附近固定显示三页（贴着首页或末页时窗口整体内移），
 * 更远的折成省略号；只缺一页的空档直接补上。
 * 例：paginationItems(5, 13) → [1, 'ellipsis', 4, 5, 6, 'ellipsis', 13]
 */
export function paginationItems(page: number, totalPages: number): PageItem[] {
  if (!Number.isInteger(totalPages) || totalPages <= 0) return []
  const current = Math.min(Math.max(1, page), totalPages)

  const windowStart = Math.max(1, Math.min(current - 1, totalPages - 2))
  const windowEnd = Math.min(totalPages, Math.max(current + 1, 3))
  const anchors = new Set<number>([1, totalPages])
  for (let nearby = windowStart; nearby <= windowEnd; nearby++) anchors.add(nearby)

  const sorted = [...anchors].sort((a, b) => a - b)
  const items: PageItem[] = []
  sorted.forEach((number, index) => {
    const previous = sorted[index - 1]
    if (previous !== undefined) {
      const gap = number - previous
      if (gap === 2) items.push(previous + 1)
      else if (gap > 2) items.push('ellipsis')
    }
    items.push(number)
  })
  return items
}
