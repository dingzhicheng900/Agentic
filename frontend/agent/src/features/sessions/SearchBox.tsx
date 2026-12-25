import { useEffect, useRef } from 'react'
import { SearchIcon } from 'lucide-react'
import { Input } from '@/components/ui/input'
import { searchHotkeyHint, sessionsCopy } from './copy'

/**
 * 对话搜索框（本地按标题过滤）：
 * ⌘K / Ctrl+K 全局聚焦——Chrome 的 Ctrl+K 是聚焦地址栏，必须 preventDefault；
 * Escape 清空关键词（焦点在输入框里时）。
 */
export function SearchBox({ value, onChange }: { value: string; onChange: (next: string) => void }) {
  const wrapperRef = useRef<HTMLDivElement>(null)

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === 'k') {
        event.preventDefault()
        const input = wrapperRef.current?.querySelector('input')
        input?.focus()
        input?.select()
      }
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [])

  return (
    <div ref={wrapperRef} className="relative px-3 pb-2">
      <SearchIcon
        aria-hidden
        className="text-muted-foreground pointer-events-none absolute top-1/2 start-5 size-4 -translate-y-1/2"
      />
      <Input
        type="search"
        value={value}
        onChange={(event) => onChange(event.target.value)}
        onKeyDown={(event) => {
          if (event.key === 'Escape') onChange('')
        }}
        placeholder={sessionsCopy.searchPlaceholder}
        aria-label={sessionsCopy.searchLabel}
        className="h-9 ps-8 text-sm pointer-coarse:h-10"
      />
      <kbd className="text-muted-foreground pointer-events-none absolute top-1/2 end-5 -translate-y-1/2 rounded border px-1 font-mono text-[10px]">
        {searchHotkeyHint()}
      </kbd>
    </div>
  )
}
