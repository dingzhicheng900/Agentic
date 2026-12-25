import { useNavigate } from 'react-router'
import { CircleAlertIcon } from 'lucide-react'
import { Button } from '@/components/ui/button'
import type { ApiError } from '@/shared/api/http'
import { commonCopy } from '@/shared/constants/copy'

/**
 * 整块错误面板，按错误类型分派可用动作（修 C1 / C2）：
 * 404 是会话不存在，重试没有意义，只给「返回首页」；其余给「重试」（重建 runtime）。
 * 图标 + 文字一起表达错误，不只靠红色（修 D7）。
 */
export function ErrorPanel({
  error,
  onRetry,
  notFoundText,
}: {
  error: ApiError
  onRetry: () => void
  notFoundText?: string
}) {
  const navigate = useNavigate()
  const notFound = error.status === 404

  return (
    <div className="flex flex-1 flex-col items-center justify-center gap-4 p-6 text-center">
      <p role="alert" className="text-destructive flex items-center gap-1.5 text-sm">
        <CircleAlertIcon aria-hidden className="size-4 shrink-0" />
        {notFound ? (notFoundText ?? error.message) : error.message}
      </p>
      <div className="flex gap-2">
        {!notFound && (
          <Button variant="outline" onClick={onRetry}>
            {commonCopy.retry}
          </Button>
        )}
        <Button variant="outline" onClick={() => navigate('/')}>
          {commonCopy.backHome}
        </Button>
      </div>
    </div>
  )
}
