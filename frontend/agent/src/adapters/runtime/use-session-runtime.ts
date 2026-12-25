import { useEffect, useMemo, useState } from 'react'
import { useAgUiRuntime } from '@assistant-ui/react-ag-ui'
import { ExportedMessageRepository } from '@assistant-ui/react'
import { API_BASE, ApiError, aguiFetch } from '@/shared/api/http'
import { endpoints } from '@/shared/api/endpoints'
import { HOME_SUGGESTIONS } from '@/shared/constants/suggestions'
import { messagesApi } from '@/entities/message'
import { TurnOnlyHttpAgent, toReplayMessages, translateA2aProgress, translateSubagentEvents } from '@/adapters/agui'
import { collectUserActions, createSessionA2ui, interceptA2uiSnapshots, parseA2uiRecords } from '@/adapters/a2ui'

// 会话内空线程的示例提示词（驱动 registry 的 ThreadSuggestions）；模块级常量，避免每次渲染换身份
const suggestions = HOME_SUGGESTIONS.map((suggestion) => ({ prompt: suggestion.prompt }))

/**
 * 一个会话一个 runtime：装配 TurnOnlyHttpAgent（只发本轮新增消息）与历史 adapter（REST → AG-UI）。
 * A2UI：每会话一个桥接实例，agent.use 挂上拦截操作符——a2ui-surface 快照接走喂给官方渲染器，
 * 不再往 assistant-ui 下游放（它的内置管线会按自家方言合成 present 部件）；历史加载后先回放画面。
 * 历史拉不到时先给空会话，把错误交给调用方展示与重试。
 */
export function useSessionRuntime(sessionId: string) {
  const [loadError, setLoadError] = useState<ApiError | null>(null)

  // A2UI 桥接：动作发送方由 SessionRuntime 里 Provider 之内的绑定组件经实例方法注册；
  // SessionRuntime 以 sessionId 为 key 重建，一个会话一个实例，所以这里不需要按 sessionId 记忆
  const sessionA2ui = useMemo(() => createSessionA2ui(), [])

  // AG-UI 的 threadId 就是会话 id；跨域带 Cookie 由 aguiFetch 负责
  const agent = useMemo(() => {
    const instance = new TurnOnlyHttpAgent({
      url: `${API_BASE}${endpoints.agui}`,
      threadId: sessionId,
      fetch: aguiFetch,
    })
    // 拦截 a2ui-surface 快照：交给会话 A2UI，并从 assistant-ui 的下游流里去掉；
    // 子 agent 与 A2A 远端的 CUSTOM 事件翻译成带 subagentRunId 的原生事件（原事件不再放行），
    // assistant-ui 会把它们缓冲成独立作用域、投影成工具调用上的嵌套消息
    instance.use((input, next) =>
      next
        .run(input)
        .pipe(
          interceptA2uiSnapshots((snapshot) => sessionA2ui.apply(snapshot)),
          translateSubagentEvents(),
          translateA2aProgress(),
        ),
    )
    return instance
  }, [sessionId, sessionA2ui])

  const history = useMemo(
    () => ({
      async load() {
        setLoadError(null)
        try {
          const rows = await messagesApi.history(sessionId)
          // 先把落库的画面回放进渲染器，再给消息仓库——线程渲染时画面已经就位。
          // assistant 行带画面记录；user_action 行是界面动作（卡片已提交状态播种 + 所选值回填），两者别混：
          // a2ui 列在两种行上是不同形状，parseA2uiRecords 只吃 assistant 行
          sessionA2ui.replay(
            rows.flatMap((row) => (row.role === 'assistant' ? parseA2uiRecords(row.a2ui) : [])),
            collectUserActions(rows),
          )
          // 有块序列的行按与实时一致的拆分规则还原成多条助手消息；老数据退回拍平形态（见 replay-messages.ts）
          return ExportedMessageRepository.fromArray(toReplayMessages(rows))
        } catch (e) {
          // 历史拉不到（比如会话已被删除）：先给空会话，由外层展示错误和重试
          setLoadError(e instanceof ApiError ? e : new ApiError(0, '历史消息加载失败'))
          return ExportedMessageRepository.fromArray([])
        }
      },
      // 对话由服务端记忆并落库，前端不负责持久化
      append: async () => undefined,
    }),
    [sessionId, sessionA2ui],
  )

  const runtime = useAgUiRuntime({ agent, adapters: { history }, suggestions })

  // 卸载即断开：进行中的生成会随后端「断连即中断」停下。
  // A2UI 桥接的释放走延迟 dispose：React StrictMode（开发模式）对 effect 做假卸载再重挂，
  // 立即 dispose 会把 MessageProcessor 的动作订阅清空——画面还在，点按钮却没了动作
  useEffect(() => {
    sessionA2ui.cancelDispose()
    return () => {
      agent.abortRun()
      sessionA2ui.scheduleDispose()
    }
  }, [agent, sessionA2ui])

  return { runtime, loadError, sessionA2ui }
}
