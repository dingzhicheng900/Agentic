import { createContext, useContext } from 'react'
import type { SessionA2ui } from './session-a2ui'

/**
 * 会话 A2UI 实例的 context：use-session-runtime 创建实例，SessionRuntime 在
 * AssistantRuntimeProvider 之下 provide，画面挂载组件（features/thread）读取。
 * context 定义在 adapters/a2ui，因为 features 可以依赖 adapters，反向不行。
 */
export const SessionA2uiContext = createContext<SessionA2ui | null>(null)

/** 当前会话的 A2UI 桥接实例；只在会话线程组件树内可用 */
export function useSessionA2ui(): SessionA2ui {
  const sessionA2ui = useContext(SessionA2uiContext)
  if (!sessionA2ui) {
    throw new Error('useSessionA2ui 必须在 SessionA2uiContext.Provider 之内使用')
  }
  return sessionA2ui
}
