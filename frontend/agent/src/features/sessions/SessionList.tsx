import { useParams } from 'react-router'
import { CircleAlertIcon } from 'lucide-react'
import { Skeleton } from '@/components/ui/skeleton'
import { filterSessionsByTitle, groupSessionsByTime, useSessionStore } from '@/entities/session'
import { GROUP_LABELS, sessionsCopy } from './copy'
import { SessionGroup } from './SessionGroup'
import { SessionListItem } from './SessionListItem'

/**
 * 对话列表：加载态用骨架条（修 C5），按 updatedAt 时间分组（今天 / 本周 / 更早），
 * 搜索是本地标题过滤；错误条不阻断已有列表（修 C1）。
 */
export function SessionList({ keyword }: { keyword: string }) {
  const sessions = useSessionStore((state) => state.sessions)
  const loading = useSessionStore((state) => state.loading)
  const error = useSessionStore((state) => state.error)
  const refresh = useSessionStore((state) => state.refresh)
  const { sessionId } = useParams()

  if (loading) {
    return (
      <div role="status" aria-busy="true" className="flex flex-col gap-2 px-1 py-2">
        <span className="sr-only">{sessionsCopy.loading}</span>
        {[0, 1, 2, 3].map((item) => (
          <Skeleton key={item} className="h-9 w-full rounded-lg motion-reduce:animate-none" />
        ))}
      </div>
    )
  }

  const matched = filterSessionsByTitle(sessions, keyword)
  const groups = groupSessionsByTime(matched)

  return (
    <div className="flex flex-col gap-1">
      {error && (
        <div role="alert" className="text-destructive mx-1 mb-1 flex items-start gap-1.5 text-xs">
          <CircleAlertIcon aria-hidden className="mt-px size-3.5 shrink-0" />
          <span className="min-w-0 flex-1">{error}</span>
          <button
            type="button"
            className="shrink-0 px-1 underline pointer-coarse:min-h-10"
            onClick={() => void refresh()}
          >
            {sessionsCopy.retry}
          </button>
        </div>
      )}

      {groups.length === 0 ? (
        <p className="px-3 py-2 text-sm opacity-70">
          {keyword.trim() ? sessionsCopy.noMatch(keyword.trim()) : sessionsCopy.empty}
        </p>
      ) : (
        groups.map((group) => (
          <SessionGroup key={group.key} label={GROUP_LABELS[group.key]}>
            {group.sessions.map((session) => (
              <SessionListItem
                key={session.id}
                session={session}
                active={session.id === sessionId}
              />
            ))}
          </SessionGroup>
        ))
      )}
    </div>
  )
}
