import { useParams } from 'react-router'
import { MenuIcon } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { commonCopy } from '@/shared/constants/copy'
import { useSessionStore } from '@/entities/session'

/** 窄屏顶栏：汉堡按钮打开侧栏抽屉 + 当前对话标题 */
export function AppTopBar({ onOpenSidebar }: { onOpenSidebar: () => void }) {
  const { sessionId } = useParams()
  const title = useSessionStore(
    (state) => state.sessions.find((session) => session.id === sessionId)?.title,
  )

  return (
    <header className="flex h-11 shrink-0 items-center gap-1 border-b px-2">
      <Button
        variant="ghost"
        size="icon-sm"
        className="size-9 shrink-0 pointer-coarse:size-10"
        aria-label={commonCopy.openSidebar}
        title={commonCopy.openSidebar}
        onClick={onOpenSidebar}
      >
        <MenuIcon aria-hidden />
      </Button>
      <span className="min-w-0 flex-1 truncate font-serif text-sm font-medium">{title}</span>
    </header>
  )
}
