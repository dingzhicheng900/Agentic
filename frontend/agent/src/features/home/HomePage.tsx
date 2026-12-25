import { useState, type FormEvent, type KeyboardEvent } from 'react'
import { useNavigate } from 'react-router'
import { ArrowUpIcon, CircleAlertIcon, Loader2Icon } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { Textarea } from '@/components/ui/textarea'
import { cn } from '@/lib/utils'
import { ApiError } from '@/shared/api/http'
import { sessionUrl } from '@/shared/lib/routes'
import { homeCenterClass, homeScrollClass } from '@/shared/constants/layout'
import { HOME_SUGGESTIONS } from '@/shared/constants/suggestions'
import { useSessionStore } from '@/entities/session'
import { homeCopy } from './copy'

/**
 * 首页空态：输入台直接可用，提交时自动建会话（已有空会话则复用）并带着草稿跳转，
 * 由会话线程自动发出（修 A1 两步开对话、A2 空会话堆积、A3 没有能力引导）。
 */
export function HomePage() {
  const create = useSessionStore((state) => state.create)
  const navigate = useNavigate()
  const [draft, setDraft] = useState('')
  const [starting, setStarting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function submit(text: string) {
    const value = text.trim()
    if (!value || starting) return
    setStarting(true)
    setError(null)
    try {
      const session = await create()
      // 成功后不复位 starting：路由切走前保持乐观反馈（网络慢时不像卡住）
      navigate(sessionUrl(session.id), { state: { draft: value } })
    } catch (e) {
      // 失败保留草稿，用户可以就地重试
      setError(e instanceof ApiError ? e.message : homeCopy.createFailed)
      setStarting(false)
    }
  }

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    void submit(draft)
  }

  // 回车发送、Shift+Enter 换行；移动端虚拟键盘的发送键同样生效
  function onKeyDown(event: KeyboardEvent<HTMLTextAreaElement>) {
    if (event.key === 'Enter' && !event.shiftKey) {
      event.preventDefault()
      void submit(draft)
    }
  }

  return (
    // 外层只做滚动容器：内容矮时内层 m-auto 居中，内容高于视口时整块可滚、不会裁掉顶部
    <div className={homeScrollClass}>
      <div className={homeCenterClass}>
        <h1 className="font-serif text-center text-2xl font-semibold tracking-tight">
          {homeCopy.title}
        </h1>

        <form onSubmit={onSubmit} className="w-full max-w-2xl">
          <div className="border-line bg-surface focus-within:border-foreground/30 flex flex-col rounded-(--composer-radius) border transition-[border-color]">
            <Textarea
              value={draft}
              onChange={(event) => setDraft(event.target.value)}
              onKeyDown={onKeyDown}
              placeholder={homeCopy.placeholder}
              aria-label={homeCopy.inputLabel}
              rows={3}
              className="text-base shadow-none outline-none border-0 bg-transparent px-4 pt-3 resize-none"
            />
            <div className="flex items-center justify-end gap-2 px-3 pb-3">
              <Button
                type="submit"
                size="sm"
                disabled={starting || !draft.trim()}
                aria-label={homeCopy.send}
                className="bg-ochre text-on-ochre hover:bg-ochre/85"
              >
                {starting ? (
                  <Loader2Icon aria-hidden className="animate-spin motion-reduce:animate-none" />
                ) : (
                  <ArrowUpIcon aria-hidden />
                )}
                {starting ? homeCopy.sending : homeCopy.send}
              </Button>
            </div>
          </div>

          {error && (
            <p role="alert" className="text-destructive mt-2 flex items-center gap-1.5 text-sm">
              <CircleAlertIcon aria-hidden className="size-4 shrink-0" />
              {error}
              <Button variant="outline" size="sm" className="ms-1 h-7" onClick={() => void submit(draft)}>
                {homeCopy.retry}
              </Button>
            </p>
          )}
        </form>

        <div className={cn('w-full max-w-2xl transition-opacity', draft.trim() && 'opacity-60')}>
          <p className="text-muted-foreground mb-2 text-xs">{homeCopy.suggestionsHeading}</p>
          <ul className="flex flex-col gap-1">
            {HOME_SUGGESTIONS.map((suggestion, index) => (
              <li key={suggestion.prompt}>
                <button
                  type="button"
                  disabled={starting}
                  onClick={() => void submit(suggestion.prompt)}
                  className="hover:bg-accent hover:text-accent-foreground flex w-full items-baseline gap-3 rounded-lg px-3 py-2 text-start text-sm disabled:opacity-60 pointer-coarse:min-h-10"
                >
                  <span aria-hidden className="text-muted-foreground font-mono text-xs tabular-nums">
                    {String(index + 1).padStart(2, '0')}
                  </span>
                  {suggestion.prompt}
                </button>
              </li>
            ))}
          </ul>
        </div>
      </div>
    </div>
  )
}
