import { useRef, type KeyboardEvent } from 'react'
import { cn } from '@/lib/utils'

export type SegmentedOption<T extends string> = { value: T; label: string }

/**
 * 单选分段控件（视觉同登录页的「登录 / 注册」切换）：radiogroup 语义，
 * 左右 / 上下方向键在选项间循环移动并选中，焦点跟着走。
 * 例：<SegmentedControl aria-label="时间范围" value={range} onChange={setRange} options={[{ value: '7d', label: '近 7 天' }]} />
 */
export function SegmentedControl<T extends string>({
  options,
  value,
  onChange,
  disabled = false,
  className,
  ...rest
}: {
  options: readonly SegmentedOption<T>[]
  value: T
  onChange: (value: T) => void
  /** 没有可见文字标签时必须给，例如「时间范围」 */
  'aria-label': string
  disabled?: boolean
  className?: string
}) {
  const buttons = useRef<(HTMLButtonElement | null)[]>([])
  const checkedIndex = options.findIndex((option) => option.value === value)
  // 当前值不在选项里（还没初始化）时，焦点落在第一项，保证键盘进得来
  const tabIndexStop = checkedIndex === -1 ? 0 : checkedIndex

  function onKeyDown(event: KeyboardEvent<HTMLButtonElement>, position: number) {
    const isPrev = event.key === 'ArrowLeft' || event.key === 'ArrowUp'
    const isNext = event.key === 'ArrowRight' || event.key === 'ArrowDown'
    if (!isPrev && !isNext) return
    event.preventDefault()
    if (disabled || options.length === 0) return
    const step = isPrev ? -1 : 1
    const next = (position + step + options.length) % options.length
    const option = options[next]
    if (!option) return
    onChange(option.value)
    buttons.current[next]?.focus()
  }

  return (
    <div
      role="radiogroup"
      className={cn('bg-muted flex rounded-lg p-1 text-sm', className)}
      {...rest}
    >
      {options.map((option, position) => {
        const checked = position === checkedIndex
        return (
          <button
            key={option.value}
            ref={(node) => {
              buttons.current[position] = node
            }}
            type="button"
            role="radio"
            aria-checked={checked}
            tabIndex={position === tabIndexStop ? 0 : -1}
            disabled={disabled}
            onClick={() => onChange(option.value)}
            onKeyDown={(event) => onKeyDown(event, position)}
            className={cn(
              'flex-1 rounded-md px-3 py-1.5 whitespace-nowrap outline-none transition-colors focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-50 pointer-coarse:min-h-10',
              checked
                ? 'bg-background text-foreground font-medium'
                : 'text-muted-foreground hover:text-foreground',
            )}
          >
            {option.label}
          </button>
        )
      })}
    </div>
  )
}
