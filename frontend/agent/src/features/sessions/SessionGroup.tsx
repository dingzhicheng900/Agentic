import type { ReactNode } from 'react'

/** 时间分组（今天 / 本周 / 更早）：标题 sticky，滚动时保持可见 */
export function SessionGroup({ label, children }: { label: string; children: ReactNode }) {
  return (
    <section aria-label={label}>
      <h2 className="text-muted-foreground bg-sidebar/95 sticky top-0 z-10 px-3 pt-2 pb-1 text-xs tracking-[0.04em] backdrop-blur">
        {label}
      </h2>
      {children}
    </section>
  )
}
