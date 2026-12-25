import { useState } from 'react'
import { useNavigate } from 'react-router'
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
import { ApiError } from '@/shared/api/http'
import { useSessionStore, type SessionView } from '@/entities/session'
import { sessionsCopy } from './copy'

/** 删除对话：删的是当前打开的那条就回首页 */
export function DeleteSessionDialog({
  session,
  active,
  open,
  onOpenChange,
}: {
  session: SessionView
  active: boolean
  open: boolean
  onOpenChange: (open: boolean) => void
}) {
  const remove = useSessionStore((state) => state.remove)
  const navigate = useNavigate()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function onDelete() {
    setBusy(true)
    setError(null)
    try {
      await remove(session.id)
      onOpenChange(false)
      if (active) navigate('/', { replace: true })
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
          <DialogTitle className="font-serif">{sessionsCopy.deleteTitle}</DialogTitle>
          <DialogDescription>{sessionsCopy.deleteDescription(session.title)}</DialogDescription>
        </DialogHeader>
        {error && (
          <p role="alert" className="text-destructive flex items-start gap-1.5 text-sm">
            <CircleAlertIcon aria-hidden className="mt-0.5 size-4 shrink-0" />
            <span className="min-w-0">{error}</span>
          </p>
        )}
        <DialogFooter>
          <Button type="button" variant="outline" onClick={() => onOpenChange(false)} disabled={busy}>
            {sessionsCopy.cancel}
          </Button>
          <Button type="button" variant="destructive" onClick={onDelete} disabled={busy}>
            {sessionsCopy.confirmDelete}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
