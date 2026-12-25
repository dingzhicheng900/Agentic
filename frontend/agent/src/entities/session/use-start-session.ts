import { useCallback, useState } from 'react'
import { useNavigate } from 'react-router'
import { ApiError } from '@/shared/api/http'
import { sessionUrl } from '@/shared/lib/routes'
import { useSessionStore } from './store'

/**
 * 新建（或复用空）会话并跳转过去；侧栏按钮和首页空态共用。
 * 放在 entities 而不是某个 feature：两个互不隶属的 feature 都要用，跨 feature 不能直接互引。
 */
export function useStartSession() {
  const create = useSessionStore((state) => state.create)
  const navigate = useNavigate()
  const [starting, setStarting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const start = useCallback(async () => {
    setStarting(true)
    setError(null)
    try {
      navigate(sessionUrl((await create()).id))
    } catch (e) {
      setError(e instanceof ApiError ? e.message : '新建会话失败，请稍后重试')
    } finally {
      setStarting(false)
    }
  }, [create, navigate])

  return { start, starting, error }
}
