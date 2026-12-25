import { SquareIcon } from 'lucide-react'

/** 「已停止」标记：停止后半截正文照常保留，只加一行说明，不做闪烁（修 B7） */
export function StoppedMarker({ label }: { label: string }) {
  return (
    <span
      data-slot="stopped-marker"
      className="text-muted-foreground ms-auto inline-flex shrink-0 items-center gap-1 text-xs"
    >
      <SquareIcon aria-hidden className="size-3 fill-current" />
      {label}
    </span>
  )
}
