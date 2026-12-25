import { useEffect, useState } from 'react'

/** 只在 active 时按 interval 触发重渲染，让「进行中」的耗时实时跳动；不 active 时一个定时器都不挂 */
export function useTick(active: boolean, interval = 200): number {
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => {
    if (!active) return
    const timer = setInterval(() => setNow(Date.now()), interval)
    return () => clearInterval(timer)
  }, [active, interval])
  return now
}
