import { CircleAlertIcon, Loader2Icon } from 'lucide-react'
import { Button } from '@/components/ui/button'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { commonCopy } from '@/shared/constants/copy'

/**
 * 通用确认弹窗：说清后果 → 确认 / 取消。忙的时候两个按钮都禁用，失败文案就地显示、不打断操作。
 * 例：<ConfirmDialog open title="删除会话" description="将删除 3 个会话，无法恢复。" confirmLabel="删除" tone="destructive" onConfirm={remove} />
 */
export function ConfirmDialog({
  open,
  onOpenChange,
  title,
  description,
  confirmLabel,
  cancelLabel,
  tone = 'default',
  busy = false,
  error,
  onConfirm,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  title: string
  /** 说明这次操作会带来什么，写清后果 */
  description: string
  confirmLabel: string
  cancelLabel?: string
  /** destructive：确认按钮用删除红，用于删除这类撤不回的操作 */
  tone?: 'default' | 'destructive'
  /** 提交中：两个按钮都禁用，确认按钮转圈 */
  busy?: boolean
  /** 就地显示的失败文案；没有失败时为 null */
  error?: string | null
  onConfirm: () => void
}) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle className="font-serif">{title}</DialogTitle>
          <DialogDescription>{description}</DialogDescription>
        </DialogHeader>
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
            {cancelLabel ?? commonCopy.cancel}
          </Button>
          <Button
            type="button"
            variant={tone === 'destructive' ? 'destructive' : 'default'}
            onClick={onConfirm}
            disabled={busy}
          >
            {busy && <Loader2Icon aria-hidden className="animate-spin motion-reduce:animate-none" />}
            {confirmLabel}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
