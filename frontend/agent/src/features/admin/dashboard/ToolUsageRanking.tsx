import { WrenchIcon } from 'lucide-react'
import { StateView } from '@/shared/ui/StateView'
import { formatCount } from '@/shared/lib/format'
import { adminCopy } from '../copy'
import type { ToolUsage } from '../model/types'

/** 工具调用排行：等宽序号 + 工具名 + 按次数成比例的墨色横条；第一名是满条 */
export function ToolUsageRanking({ items }: { items: ToolUsage[] }) {
  if (items.length === 0) {
    return (
      <StateView
        tone="empty"
        icon={<WrenchIcon />}
        title={adminCopy.toolRankEmpty}
      />
    )
  }
  const max = items[0].count

  return (
    <ol className="flex flex-col gap-1">
      {items.map((item, index) => (
        <li
          key={item.toolName}
          className="hover:bg-accent/60 flex items-center gap-3 rounded-lg px-2 py-1.5 pointer-coarse:min-h-10"
          title={adminCopy.toolRankUnit(item.count)}
        >
          <span
            aria-hidden="true"
            className="text-muted-foreground w-5 shrink-0 font-mono text-xs tabular-nums"
          >
            {String(index + 1).padStart(2, '0')}
          </span>
          <span className="min-w-0 flex-1">
            <span className="flex items-baseline justify-between gap-2 text-sm">
              <span className="truncate">{item.label}</span>
              <span className="font-mono text-xs tabular-nums">{formatCount(item.count)}</span>
            </span>
            <span aria-hidden="true" className="bg-line mt-1 block h-1 overflow-hidden rounded-full">
              <span
                className="bg-foreground block h-full rounded-full"
                style={{ width: `${(item.count / max) * 100}%` }}
              />
            </span>
          </span>
        </li>
      ))}
    </ol>
  )
}
