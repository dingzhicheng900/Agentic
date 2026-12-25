import { CircleAlertIcon, CircleCheckIcon, InfoIcon } from 'lucide-react'
import { useToastStore } from './toast-store'

/**
 * 全局提示条的宿主：挂在路由之外（app/AppProviders），
 * 所以「登录已失效」这类提示在跳转到 /login 之后仍然看得见。
 * live region 放在常驻容器上（评审 P2-7）：容器不随内容一起插入/移除，
 * 屏幕阅读器才能播报「后来才出现」的条目；条目自身只做纯内容插入，不再各自声明 role/aria-live。
 */
export function ToastHost() {
  const toasts = useToastStore((state) => state.toasts)
  const dismiss = useToastStore((state) => state.dismiss)

  return (
    <div
      role="status"
      aria-live="polite"
      className="pointer-events-none fixed inset-x-0 bottom-4 z-50 flex flex-col items-center gap-2 px-4"
    >
      {toasts.map((toast) => (
        <button
          key={toast.id}
          type="button"
          onClick={() => dismiss(toast.id)}
          className="bg-background text-foreground pointer-events-auto flex max-w-sm items-center gap-2 rounded-lg border px-3 py-2 text-left text-sm shadow-md"
        >
          {toast.tone === 'error' ? (
            <CircleAlertIcon className="text-destructive size-4 shrink-0" aria-hidden />
          ) : toast.tone === 'success' ? (
            <CircleCheckIcon className="text-ok size-4 shrink-0" aria-hidden />
          ) : (
            <InfoIcon className="text-muted-foreground size-4 shrink-0" aria-hidden />
          )}
          <span className="min-w-0">{toast.text}</span>
        </button>
      ))}
    </div>
  )
}
