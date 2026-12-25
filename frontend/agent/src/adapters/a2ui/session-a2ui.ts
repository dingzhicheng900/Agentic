import { MessageProcessor, type SurfaceModel } from '@a2ui/web_core'
import { basicCatalog, injectBasicCatalogStyles } from '@a2ui/web_core/catalogs/basic/v1'
import type { ReactCatalogComponent } from '@a2ui/react'
import type { ActivitySnapshotEvent } from '@ag-ui/core'
import {
  operationsSurfaceId,
  snapshotOperations,
  snapshotToolCallId,
  snapshotToolName,
  submittedUpdateOperations,
  type A2uiSurfaceError,
  type A2uiSurfaceRecord,
  type A2uiUserAction,
} from './a2ui-mapping'

/**
 * 会话级 A2UI 桥接：把拦截到的规范原样快照喂给官方 MessageProcessor，维护
 * toolCallId → 画面记录（含渲染错误）的可订阅映射，供历史回放与画面挂载使用。
 * 一个会话一个实例（use-session-runtime 按 sessionId 创建，卸载时 dispose）。
 * 渲染器包在导入时注册自定义元素，只能出现在这个文件；纯映射在 a2ui-mapping.ts。
 */

// 官方基础目录的默认样式是零优先级 :where()，项目令牌在 tokens.css 的映射自然覆盖；
// 全页只调一次，重复调用无害但没必要
let stylesInjected = false

/** 用户在画面上的动作（MessageProcessor 的 ActionPayload，规范定义的 action） */
export interface A2uiActionPayload {
  name: string
  surfaceId: string
  sourceComponentId: string
  timestamp: string
  context: Record<string, unknown>
  /** ActionPayload 自带开放键（catalogId / userMessage 等），保持可整体转交 */
  [key: string]: unknown
}

export interface SessionA2ui {
  /** 接走一帧快照：喂给 MessageProcessor 并登记画面记录 */
  apply(snapshot: ActivitySnapshotEvent): void
  /** 按工具调用 id 查画面记录 */
  recordOf(toolCallId: string): A2uiSurfaceRecord | undefined
  /** 该工具调用的画面渲染错误；有错误的画面显示「未能显示」 */
  errorOf(toolCallId: string): A2uiSurfaceError | undefined
  /** 按工具调用 id 取渲染器里的 SurfaceModel（给 <A2uiSurface>） */
  surfaceOf(toolCallId: string): SurfaceModel<ReactCatalogComponent> | undefined
  /** 历史回放：把落库的画面记录重新喂给 MessageProcessor；submittedActions 是历史里的界面动作（已提交状态播种 + 所选值回填） */
  replay(records: readonly A2uiSurfaceRecord[], submittedActions?: readonly A2uiUserAction[]): void
  /** 记一个画面的已提交状态（surfaceId → 动作）：实时点按即记（先于发送），同一画面以第一次为准 */
  markSubmitted(action: A2uiActionPayload): void
  /** 该画面是否已提交（返回触发提交的动作，未提交为 undefined） */
  submittedOf(surfaceId: string): A2uiActionPayload | undefined
  /**
   * 注册画面动作的发送方（SessionThread 的 A2uiActionBridge 用 createA2uiActionSender 构造，
   * thread 绑定来自 runtime，实例创建时还没有 runtime，所以后注册）。
   * 再次注册替换前一次；传 null 注销（组件卸载时）。
   */
  registerActionSender(send: ((action: A2uiActionPayload) => void) | null): void
  /** 订阅记录变化（新画面 / 渲染错误），返回退订函数 */
  subscribe(listener: () => void): () => void
  /** 延迟释放（React StrictMode 的假卸载会经 cancelDispose 救回） */
  scheduleDispose(): void
  /** 取消待执行的延迟释放 */
  cancelDispose(): void
}

export function createSessionA2ui(): SessionA2ui {
  if (!stylesInjected) {
    injectBasicCatalogStyles()
    stylesInjected = true
  }

  /** toolCallId → 记录；插入顺序即挂载顺序 */
  const records = new Map<string, A2uiSurfaceRecord>()
  /** surfaceId → 渲染错误（渲染器按 surfaceId 报错，这里换算回 toolCallId） */
  const errors = new Map<string, A2uiSurfaceError>()
  /** surfaceId → 触发提交的动作：提交后画面只读（含刷新恢复），同一画面以第一次为准 */
  const submitted = new Map<string, A2uiActionPayload>()
  const listeners = new Set<() => void>()
  /** 画面动作的发送方（Provider 内部的绑定组件注册）；尚未注册时动作被丢弃 */
  let actionSender: ((action: A2uiActionPayload) => void) | null = null

  const processor = new MessageProcessor(
    [basicCatalog],
    // 动作回传：用户点按钮、提交表单。载荷是规范定义的 action，不经过 assistant-ui 的 A2UI 渲染路径；
    // 先记已提交（点按即锁定，防双击），再交给发送方（thread.append 传输，「生成中先推迟」由发送方负责）
    (action) => {
      markSubmitted(action)
      actionSender?.(action)
    },
    {
      // 渲染器报错（画面数据结构有问题、组件执行失败等）记到对应画面，界面显示「未能显示」，不会一直占位
      errorHandler: (error) => {
        const body = error.error
        const surfaceId = body && typeof body === 'object' ? body.surfaceId : undefined
        if (typeof surfaceId !== 'string' || !surfaceId) return
        errors.set(surfaceId, {
          code: typeof body.code === 'string' ? body.code : 'UNKNOWN',
          message: typeof body.message === 'string' ? body.message : '',
        })
        listeners.forEach((listener) => listener())
      },
    },
  )

  function notify() {
    listeners.forEach((listener) => listener())
  }

  function markSubmitted(action: A2uiActionPayload) {
    if (!action.surfaceId || submitted.has(action.surfaceId)) return
    submitted.set(action.surfaceId, action)
    notify()
  }

  /**
   * 已提交画面的所选值回填（刷新恢复后卡片不再空白）：按提交按钮 action.context 的 @path 绑定
   * 把 context 值写回数据模型（官方 updateDataModel 操作）。live 提交不需要——渲染器数据模型本来就持有这些值。
   */
  function applySubmittedValues(record: A2uiSurfaceRecord, action: A2uiUserAction) {
    const operations = submittedUpdateOperations(record, action)
    if (operations.length === 0) return
    processor.processMessages(operations as Parameters<typeof processor.processMessages>[0])
  }

  /** 延迟 dispose 的定时器：StrictMode 的假卸载（cleanup → 重新 effect）会救回，真卸载才真正释放 */
  let disposeTimer: ReturnType<typeof setTimeout> | null = null

  return {
    apply(snapshot) {
      const toolCallId = snapshotToolCallId(snapshot)
      const toolName = snapshotToolName(snapshot)
      const operations = snapshotOperations(snapshot)
      const surfaceId = operationsSurfaceId(operations)
      if (!toolCallId || !toolName || !surfaceId || operations.length === 0) {
        // 缺关键字段的快照没法挂到工具调用上：丢弃（后端不会发这种帧，防御而已）
        return
      }
      records.set(toolCallId, { toolCallId, toolName, surfaceId, operations })
      // 官方 MessageProcessor 吃规范原样的操作；同一 surfaceId 已存在时跳过
      // （重复 apply 会触发渲染器"already exists"错误并把画面标记成渲染失败）
      if (!processor.getSurface(surfaceId)) {
        processor.processMessages(operations as Parameters<typeof processor.processMessages>[0])
      }
      notify()
    },

    recordOf(toolCallId) {
      return records.get(toolCallId)
    },

    errorOf(toolCallId) {
      const record = records.get(toolCallId)
      return record ? errors.get(record.surfaceId) : undefined
    },

    surfaceOf(toolCallId) {
      const record = records.get(toolCallId)
      return record ? processor.getSurface(record.surfaceId) : undefined
    },

    replay(historyRecords, submittedActions = []) {
      // 会话 runtime 在历史加载后调用：先播种已提交状态（回填要用），再把落库的每条记录重新创建为画面
      //（已存在的跳过，同 apply 的幂等保护），已提交的画面随后回填所选值
      for (const action of submittedActions) {
        markSubmitted(action)
      }
      for (const record of historyRecords) {
        records.set(record.toolCallId, record)
        if (!processor.getSurface(record.surfaceId)) {
          processor.processMessages(record.operations as Parameters<typeof processor.processMessages>[0])
        }
        const action = submitted.get(record.surfaceId)
        if (action) {
          applySubmittedValues(record, action)
        }
      }
      notify()
    },

    markSubmitted,

    submittedOf(surfaceId) {
      return submitted.get(surfaceId)
    },

    registerActionSender(send) {
      actionSender = send
    },

    subscribe(listener) {
      listeners.add(listener)
      return () => listeners.delete(listener)
    },

    /**
     * 卸载时不要立即 dispose：React StrictMode（开发模式）对每个 effect 执行
     * 挂载 → 卸载 → 再挂载，立即 dispose 会把 MessageProcessor 的动作订阅
     * （EventEmitter.listeners）永久清空——画面还在渲染，用户点按钮却没有动作。
     * 延迟一拍，重新挂载时救回；只有真正的组件卸载才会走到释放。
     */
    scheduleDispose() {
      if (disposeTimer !== null) return
      disposeTimer = setTimeout(() => {
        disposeTimer = null
        listeners.clear()
        records.clear()
        errors.clear()
        submitted.clear()
        actionSender = null
        processor.dispose()
      }, 0)
    },

    cancelDispose() {
      if (disposeTimer !== null) {
        clearTimeout(disposeTimer)
        disposeTimer = null
      }
    },
  }
}
