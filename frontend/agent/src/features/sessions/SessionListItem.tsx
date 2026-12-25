import { useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { EllipsisIcon, PencilIcon, Trash2Icon } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'
import { sessionUrl } from '@/shared/lib/routes'
import { formatRelativeTime } from '@/shared/lib/format'
import type { SessionView } from '@/entities/session'
import { sessionsCopy } from './copy'
import { DeleteSessionDialog } from './DeleteSessionDialog'
import { RenameSessionDialog } from './RenameSessionDialog'

/**
 * 一条对话：标题 + 相对时间悬浮提示 + 「⋯」菜单。
 * 菜单按钮常显（不靠 hover），触屏才点得到（修 D6）；当前项标 aria-current（修 D3）。
 */
export function SessionListItem({ session, active }: { session: SessionView; active: boolean }) {
  const navigate = useNavigate()
  const [menuOpen, setMenuOpen] = useState(false)
  const [renaming, setRenaming] = useState(false)
  const [deleting, setDeleting] = useState(false)
  const itemRef = useRef<HTMLDivElement>(null)
  const menuButtonRef = useRef<HTMLButtonElement>(null)
  const menuRef = useRef<HTMLDivElement>(null)

  // 点菜单外面或按 Escape 就收起；菜单开着时方向键在条目间移焦点（评审 P2-4）
  useEffect(() => {
    if (!menuOpen) return
    menuRef.current?.querySelector<HTMLButtonElement>('[role="menuitem"]')?.focus()
    const onPointerDown = (event: PointerEvent) => {
      if (!itemRef.current?.contains(event.target as Node)) setMenuOpen(false)
    }
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        // 消费掉这次 Escape：Radix 看 defaultPrevented，窄屏下只关菜单、不把抽屉一起关掉（评审 P2-3）
        event.preventDefault()
        setMenuOpen(false)
        menuButtonRef.current?.focus()
        return
      }
      if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') return
      const items = Array.from(
        menuRef.current?.querySelectorAll<HTMLButtonElement>('[role="menuitem"]') ?? [],
      )
      if (items.length === 0) return
      event.preventDefault()
      const index = items.indexOf(document.activeElement as HTMLButtonElement)
      const next =
        event.key === 'ArrowDown'
          ? (index + 1) % items.length
          : (index - 1 + items.length) % items.length
      items[next]?.focus()
    }
    document.addEventListener('pointerdown', onPointerDown)
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('pointerdown', onPointerDown)
      document.removeEventListener('keydown', onKeyDown)
    }
  }, [menuOpen])

  const menuItemClass =
    'hover:bg-accent hover:text-accent-foreground flex w-full items-center gap-2 rounded-md px-2 py-2 text-start text-sm outline-none pointer-coarse:min-h-10'

  return (
    <div ref={itemRef} className="relative">
      <div
        className={cn(
          'flex items-center rounded-lg',
          // 当前项只留左侧 2px 竖线，不整行铺底色
          !active && 'hover:bg-sidebar-accent/60',
        )}
      >
        {active && (
          <span aria-hidden className="bg-foreground absolute inset-y-1.5 start-0 w-0.5 rounded-full" />
        )}
        <button
          type="button"
          onClick={() => navigate(sessionUrl(session.id))}
          aria-current={active ? 'page' : undefined}
          title={`${session.title} · ${formatRelativeTime(session.updatedAt)}`}
          className={cn(
            'min-w-0 flex-1 truncate px-3 py-2 text-start text-sm pointer-coarse:min-h-10',
            active ? 'text-foreground font-medium' : 'text-sidebar-foreground/80',
          )}
        >
          {session.title}
        </button>
        <Button
          ref={menuButtonRef}
          variant="ghost"
          size="icon-sm"
          className="me-1 size-9 shrink-0 pointer-coarse:size-10"
          aria-label={sessionsCopy.moreActions}
          aria-haspopup="menu"
          aria-expanded={menuOpen}
          onClick={() => setMenuOpen((open) => !open)}
        >
          <EllipsisIcon aria-hidden />
        </Button>
      </div>

      {menuOpen && (
        <div
          ref={menuRef}
          role="menu"
          aria-label={sessionsCopy.moreActions}
          className="bg-popover text-popover-foreground absolute end-2 top-10 z-20 min-w-32 rounded-lg border p-1 shadow-md"
        >
          <button
            role="menuitem"
            type="button"
            className={menuItemClass}
            onClick={() => {
              setMenuOpen(false)
              menuButtonRef.current?.focus()
              setRenaming(true)
            }}
          >
            <PencilIcon aria-hidden className="size-4" />
            {sessionsCopy.rename}
          </button>
          <button
            role="menuitem"
            type="button"
            className={cn(menuItemClass, 'text-destructive')}
            onClick={() => {
              setMenuOpen(false)
              menuButtonRef.current?.focus()
              setDeleting(true)
            }}
          >
            <Trash2Icon aria-hidden className="size-4" />
            {sessionsCopy.remove}
          </button>
        </div>
      )}

      <RenameSessionDialog session={session} open={renaming} onOpenChange={setRenaming} />
      <DeleteSessionDialog
        session={session}
        active={active}
        open={deleting}
        onOpenChange={setDeleting}
      />
    </div>
  )
}
