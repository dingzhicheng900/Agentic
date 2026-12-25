import { useEffect, useMemo, useRef, useState } from 'react'
import { useLocation, useNavigate, useParams } from 'react-router'
import { AssistantRuntimeProvider, AuiConfig, Tools, defineToolkit } from '@assistant-ui/react'
import { Thread } from '@/components/assistant-ui/elements/thread.aui'
import { ASK_USER_TOOL, RENDER_A2UI_TOOL } from '@/shared/constants/a2ui'
import { createA2uiActionSender, SessionA2uiContext, type A2uiActionThreadBinding, type SessionA2ui } from '@/adapters/a2ui'
import { ErrorPanel } from '@/shared/ui/ErrorPanel'
import { sessionUrl } from '@/shared/lib/routes'
import { useSessionStore } from '@/entities/session'
import { useSessionRuntime } from '@/adapters/runtime/use-session-runtime'
import { threadCopy } from './copy'
import { TurnRuler } from './parts/TurnRuler'
import { threadComponents } from './parts/thread-components'
import { A2uiSurfacePart } from './parts/A2uiSurfacePart'

/**
 * 两个 A2UI 后端工具的界面：display standalone（独立展示，不进「工作记录」折叠组）、
 * render 指向画面挂载组件。type: "backend" 必须显式写——assistant-ui 组装请求时默认过滤
 * type 为 backend 的工具，不写的话带 parameters 的条目会被当成前端工具发给后端，
 * 而 AgentScope 合并规则是同名时前端工具优先，会把后端工具盖掉。这里不声明 parameters：
 * 参数 schema 在后端，前端只负责展示。
 */
const toolkit = defineToolkit({
  [ASK_USER_TOOL]: {
    type: 'backend',
    display: 'standalone',
    render: A2uiSurfacePart,
  },
  [RENDER_A2UI_TOOL]: {
    type: 'backend',
    display: 'standalone',
    render: A2uiSurfacePart,
  },
})
const auiConfig = AuiConfig({ tools: Tools({ toolkit }) })

/** 路由 /sessions/:sessionId 的内容：一个会话对应一个 assistant-ui runtime */
export function SessionThread() {
  const { sessionId = '' } = useParams()
  // 重试 = 换一个 key 重建 runtime（历史只在 runtime 挂载时加载一次）
  const [attempt, setAttempt] = useState(0)
  return (
    <SessionRuntime
      key={`${sessionId}:${attempt}`}
      sessionId={sessionId}
      onRetry={() => setAttempt((n) => n + 1)}
    />
  )
}

function SessionRuntime({ sessionId, onRetry }: { sessionId: string; onRetry: () => void }) {
  const { runtime, loadError, sessionA2ui } = useSessionRuntime(sessionId)
  const location = useLocation()
  const navigate = useNavigate()
  // 首页输入台带过来的草稿：进会话后自动发出去（修 A1，首页一步开对话）
  const draft = (location.state as { draft?: string } | null)?.draft
  const draftSent = useRef(false)

  /**
   * 一轮生成开始、结束时刷新会话列表：首条发言会让后端把「新会话」改成内容截断，排序也随之变化。
   * 直接订阅 runtime 的线程状态并调 store 的 action，不用「返回 null 的跨 feature 通知组件」。
   */
  useEffect(() => {
    const thread = runtime.thread
    let wasRunning = thread.getState().isRunning
    return thread.subscribe(() => {
      const isRunning = thread.getState().isRunning
      // 只在开始/结束这两个沿上刷新，流式过程中的其它状态变化不算
      if (isRunning === wasRunning) return
      wasRunning = isRunning
      void useSessionStore.getState().refresh()
    })
  }, [runtime])

  useEffect(() => {
    if (!draft || draftSent.current) return
    const thread = runtime.thread
    const send = () => {
      if (draftSent.current || thread.getState().isLoading) return
      draftSent.current = true
      thread.append(draft)
      // 清掉路由 state：刷新页面不会把同一句话再发一遍
      navigate(sessionUrl(sessionId), { replace: true, state: null })
    }
    send()
    if (draftSent.current) return
    return thread.subscribe(send)
  }, [draft, runtime, navigate, sessionId])

  /**
   * Escape 停止生成（修 D8）：走 composer.cancel()，与停止按钮同一条路径（断开 SSE → 后端断连即中断）。
   * 输入框里有草稿时不抢（Escape 先留给清草稿）；已被对话框 / 菜单处理过（defaultPrevented）也不抢。
   */
  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key !== 'Escape' || event.defaultPrevented) return
      const composer = runtime.thread.composer
      const { canCancel, text } = composer.getState()
      if (!canCancel || text.trim()) return
      composer.cancel()
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [runtime])

  // 线程区外框的引用：会话刻度尺靠它找滚动容器、量自己的位置
  const wrapperRef = useRef<HTMLDivElement>(null)

  if (loadError) {
    return (
      <ErrorPanel error={loadError} onRetry={onRetry} notFoundText={threadCopy.errorNotFound} />
    )
  }

  return (
    <AssistantRuntimeProvider runtime={runtime} config={auiConfig}>
      {/* A2UI 动作发送的接线：thread 绑定来自 runtime，Provider 之内只是沿用既有挂载点 */}
      <A2uiActionBridge sessionA2ui={sessionA2ui} thread={runtime.thread} />
      {/* 画面挂载组件经 context 拿会话 A2UI 实例（context 定义在 adapters/a2ui） */}
      <SessionA2uiContext.Provider value={sessionA2ui}>
        {/* relative 给会话刻度尺当定位参照：它是 <Thread> 旁边的兄弟浮层，按 viewport 的实际矩形盖在线程区上 */}
        <div ref={wrapperRef} className="relative flex min-h-0 flex-1 flex-col">
          <Thread components={threadComponents} />
          <TurnRuler containerRef={wrapperRef} />
        </div>
      </SessionA2uiContext.Provider>
    </AssistantRuntimeProvider>
  )
}

/**
 * A2UI 画面动作 → 用户操作消息的绑定组件：把 createA2uiActionSender(thread) 构造的发送函数注册给
 * 会话 A2UI 实例（MessageProcessor 的 actionHandler 触发）。发送 = thread.append 一条用户操作消息
 * （实时显示系统操作条），动作经 runConfig.custom 透传到后端；「生成进行中先推迟、结束后再发」
 * 由发送函数排队实现。不使用库 hook useAgUiSendA2uiAction：它不产生本地消息，动作在界面上无痕。
 */
function A2uiActionBridge({
  sessionA2ui,
  thread,
}: {
  sessionA2ui: SessionA2ui
  thread: A2uiActionThreadBinding
}) {
  const send = useMemo(() => createA2uiActionSender(thread), [thread])
  useEffect(() => {
    sessionA2ui.registerActionSender(send)
    return () => sessionA2ui.registerActionSender(null)
  }, [sessionA2ui, send])
  return null
}
