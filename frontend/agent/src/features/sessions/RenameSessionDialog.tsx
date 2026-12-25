import { useState, type FormEvent } from 'react'
import { CircleAlertIcon } from 'lucide-react'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { ApiError } from '@/shared/api/http'
import { useSessionStore, type SessionView } from '@/entities/session'
import { sessionsCopy } from './copy'

/** 重命名对话：忙的时候两个按钮都禁用，失败文案就地显示，不打断列表 */
export function RenameSessionDialog({
  session,
  open,
  onOpenChange,
}: {
  session: SessionView
  open: boolean
  onOpenChange: (open: boolean) => void
}) {
  const rename = useSessionStore((state) => state.rename)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const title = String(new FormData(event.currentTarget).get('title') ?? '').trim()
    if (!title) return
    setBusy(true)
    setError(null)
    try {
      await rename(session.id, title)
      onOpenChange(false)
    } catch (e) {
      setError(e instanceof ApiError ? e.message : sessionsCopy.failureFallback)
    } finally {
      setBusy(false)
    }
  }

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        setError(null)
        onOpenChange(next)
      }}
    >
      <DialogContent>
        <DialogHeader>
          <DialogTitle className="font-serif">{sessionsCopy.renameTitle}</DialogTitle>
          <DialogDescription>{sessionsCopy.renameDescription}</DialogDescription>
        </DialogHeader>
        <form onSubmit={onSubmit} className="flex flex-col gap-4">
          <Input name="title" defaultValue={session.title} maxLength={64} required autoFocus />
          {error && (
            <p role="alert" className="text-destructive flex items-start gap-1.5 text-sm">
              <CircleAlertIcon aria-hidden className="mt-0.5 size-4 shrink-0" />
              <span className="min-w-0">{error}</span>
            </p>
          )}
          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              onClick={() => onOpenChange(false)}
              disabled={busy}
            >
              {sessionsCopy.cancel}
            </Button>
            <Button type="submit" disabled={busy}>
              {sessionsCopy.save}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
