import { MonitorIcon, MoonIcon, SunIcon } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'
import { commonCopy } from '@/shared/constants/copy'
import { useThemeStore } from './theme-store'

const OPTIONS = [
  { value: 'light', label: commonCopy.themeLight, Icon: SunIcon },
  { value: 'dark', label: commonCopy.themeDark, Icon: MoonIcon },
  { value: 'system', label: commonCopy.themeSystem, Icon: MonitorIcon },
] as const

/** 浅 / 深 / 跟随系统三态切换；折叠侧栏里收成一个循环按钮 */
export function ThemeSwitch({ compact = false }: { compact?: boolean }) {
  const preference = useThemeStore((state) => state.preference)
  const setPreference = useThemeStore((state) => state.setPreference)
  // 未知取值（localStorage 被改坏）落到「跟随系统」，与 resolveTheme 的兜底一致
  const index = Math.max(
    0,
    OPTIONS.findIndex((option) => option.value === preference),
  )
  const current = OPTIONS[index]

  if (compact) {
    const next = OPTIONS[(index + 1) % OPTIONS.length]
    const Icon = current.Icon
    return (
      <Button
        variant="ghost"
        size="icon-sm"
        className="size-10"
        aria-label={`${commonCopy.themeLabel}：${current.label}`}
        title={`${commonCopy.themeLabel}：${current.label}，点一下切到「${next.label}」`}
        onClick={() => setPreference(next.value)}
      >
        <Icon aria-hidden />
      </Button>
    )
  }

  return (
    <div
      role="group"
      aria-label={commonCopy.themeLabel}
      className="border-line bg-background/60 flex w-fit items-center gap-0.5 rounded-lg border p-0.5"
    >
      {OPTIONS.map(({ value, label, Icon }) => (
        <button
          key={value}
          type="button"
          aria-pressed={preference === value}
          aria-label={label}
          title={label}
          onClick={() => setPreference(value)}
          className={cn(
            'text-muted-foreground hover:bg-accent hover:text-accent-foreground flex size-8 items-center justify-center rounded-md transition-colors outline-none focus-visible:ring-2 focus-visible:ring-ring pointer-coarse:size-10',
            preference === value &&
              'bg-foreground text-background hover:bg-foreground hover:text-background',
          )}
        >
          <Icon aria-hidden className="size-4" />
        </button>
      ))}
    </div>
  )
}
