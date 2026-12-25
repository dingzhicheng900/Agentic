import { useCallback, useState } from 'react'

export type ElementSize = { width: number; height: number }

/**
 * 元素的内容区尺寸，随 ResizeObserver 更新；首次测量前为 null。
 * 用于要按容器宽度画图的场合（SVG 文字不能跟着非等比缩放）。
 * 返回的是回调引用：元素被卸载再挂上（比如条件渲染）时会重新观察新元素，
 * 不像 `useEffect` + `ref.current` 那样只认第一次拿到的节点。
 * 例：const { ref, size } = useElementSize<HTMLDivElement>()  →  <div ref={ref}>…</div>；size?.width
 */
export function useElementSize<T extends HTMLElement>(): {
  ref: (node: T | null) => void
  size: ElementSize | null
} {
  const [size, setSize] = useState<ElementSize | null>(null)

  const ref = useCallback((node: T | null) => {
    if (!node) return
    const observer = new ResizeObserver((entries) => {
      const entry = entries[0]
      if (!entry) return
      const { width, height } = entry.contentRect
      setSize({ width, height })
    })
    observer.observe(node)
    // React 19 会在元素卸载（或引用函数变化）时调用这个清理函数
    return () => observer.disconnect()
  }, [])

  return { ref, size }
}
