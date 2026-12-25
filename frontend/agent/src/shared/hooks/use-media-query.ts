import { useEffect, useState } from 'react'

/**
 * 订阅一条 CSS 媒体查询。用于「窄屏把侧栏换成抽屉」这类必须跟视口联动的判断，
 * 不用纯 CSS 隐藏：抽屉的焦点陷阱与滚动锁定要靠 JS 知道当前是不是窄屏。
 */
export function useMediaQuery(query: string): boolean {
  const [matches, setMatches] = useState(
    () => typeof window !== 'undefined' && window.matchMedia(query).matches,
  )

  useEffect(() => {
    const media = window.matchMedia(query)
    const onChange = () => setMatches(media.matches)
    onChange()
    media.addEventListener('change', onChange)
    return () => media.removeEventListener('change', onChange)
  }, [query])

  return matches
}
