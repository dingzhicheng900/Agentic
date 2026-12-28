import { EventType, type ActivitySnapshotEvent, type BaseEvent } from '@ag-ui/core'
import { Observable, type OperatorFunction } from 'rxjs'
import { ASK_USER_TOOL, RENDER_A2UI_TOOL, type A2uiToolName } from '@/shared/constants/a2ui'
import { MESSAGE_KIND_USER_ACTION, type MessageView } from '@/entities/message'

/**
 * A2UI 快照的纯映射：判断事件、抽取内容、登记画面、拦截操作符。
 * 不 import 渲染器（它在导入时注册自定义元素，Node 环境跑不起来，只在 session-a2ui.ts 出现），
 * 所以这里能用 vitest 直接测。

 * 线上契约（设计第 8 节）：AG-UI ACTIVITY_SNAPSHOT，activityType 固定 a2ui-surface，
 * content = { toolCallId, toolName, a2ui_operations: [官方规范原样的 A2UI 消息] }。
 */

/** AG-UI 官方 A2UI 中间件约定的 activityType */
export const A2UI_ACTIVITY_TYPE = 'a2ui-surface'

/** 一条画面记录：随回复落库的 JSON 数组元素，也是前端挂载与回放的单位 */
export interface A2uiSurfaceRecord {
  toolCallId: string
  toolName: string
  surfaceId: string
  /** 官方规范原样的 A2UI 1.0 消息（createSurface 操作），不解析、不改写 @path */
  operations: unknown[]
}

/** 画面上发生了渲染错误（MessageProcessor errorHandler 记进来） */
export interface A2uiSurfaceError {
  code: string
  message: string
}

/** 快照 content 里前端需要的字段 */
export interface A2uiSnapshotContent {
  toolCallId?: unknown
  toolName?: unknown
  a2ui_operations?: unknown
}

/** 是不是一帧 A2UI 快照（只认约定的 activityType，不认 assistant-ui 方言） */
export function isA2uiSnapshot(event: BaseEvent): event is ActivitySnapshotEvent {
  return event.type === EventType.ACTIVITY_SNAPSHOT && event.activityType === A2UI_ACTIVITY_TYPE
}

/** 从快照里抽出工具调用 id；缺了就没法挂到工具调用上，调用方应丢弃 */
export function snapshotToolCallId(snapshot: ActivitySnapshotEvent): string | undefined {
  const value = (snapshot.content as A2uiSnapshotContent | undefined)?.toolCallId
  return typeof value === 'string' && value ? value : undefined
}

export function snapshotToolName(snapshot: ActivitySnapshotEvent): string | undefined {
  const value = (snapshot.content as A2uiSnapshotContent | undefined)?.toolName
  return typeof value === 'string' && value ? value : undefined
}

/** 快照里的 a2ui_operations（官方规范原样数组）；不是数组时返回空 */
export function snapshotOperations(snapshot: ActivitySnapshotEvent): unknown[] {
  const operations = (snapshot.content as A2uiSnapshotContent | undefined)?.a2ui_operations
  return Array.isArray(operations) ? operations : []
}

/** 从 createSurface 操作里取 surfaceId（快照构造保证第一个操作是 createSurface） */
export function operationsSurfaceId(operations: readonly unknown[]): string | undefined {
  for (const operation of operations) {
    if (operation && typeof operation === 'object') {
      const createSurface = (operation as Record<string, unknown>).createSurface
      if (createSurface && typeof createSurface === 'object') {
        const surfaceId = (createSurface as Record<string, unknown>).surfaceId
        if (typeof surfaceId === 'string' && surfaceId) return surfaceId
      }
    }
  }
  return undefined
}

/**
 * 历史接口的 a2ui 字段（JSON 字符串）→ 画面记录；格式不符返回空数组，不抛错。
 * 字符串内容是协议数据，只按结构取字段，不执行其中任何东西。
 */
export function parseA2uiRecords(a2ui: string | null | undefined): A2uiSurfaceRecord[] {
  if (!a2ui) return []
  let parsed: unknown
  try {
    parsed = JSON.parse(a2ui)
  } catch {
    return []
  }
  if (!Array.isArray(parsed)) return []
  const records: A2uiSurfaceRecord[] = []
  for (const item of parsed) {
    if (!item || typeof item !== 'object') continue
    const record = item as Record<string, unknown>
    const toolCallId = record.toolCallId
    const toolName = record.toolName
    const surfaceId = record.surfaceId
    if (typeof toolCallId !== 'string' || !toolCallId) continue
    if (typeof toolName !== 'string' || !isA2uiToolName(toolName)) continue
    if (typeof surfaceId !== 'string' || !surfaceId) continue
    if (!Array.isArray(record.operations)) continue
    records.push({ toolCallId, toolName, surfaceId, operations: record.operations })
  }
  return records
}

function isA2uiToolName(name: string): name is A2uiToolName {
  return name === ASK_USER_TOOL || name === RENDER_A2UI_TOOL
}

/**
 * 用户操作消息（messages.kind=user_action）里存的界面动作：与渲染器的 ActionPayload 同形状
 * （session-a2ui 的 A2uiActionPayload），落库时整体序列化进 messages.a2ui。
 */
export interface A2uiUserAction {
  name: string
  surfaceId: string
  sourceComponentId: string
  timestamp: string
  context: Record<string, unknown>
  /** 规范 ActionPayload 的开放键（catalogId / userMessage 等），保持可整体转交 */
  [key: string]: unknown
}

/**
 * 一条用户操作消息行 → 界面动作（供已提交状态播种）；行类型不符或动作 JSON 缺 surfaceId 时返回 undefined。
 * JSON 是协议数据，只按结构取字段。
 */
export function parseUserActionRow(row: MessageView): A2uiUserAction | undefined {
  if (row.role !== 'user' || row.kind !== MESSAGE_KIND_USER_ACTION || !row.a2ui) return undefined
  let parsed: unknown
  try {
    parsed = JSON.parse(row.a2ui)
  } catch {
    return undefined
  }
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return undefined
  const surfaceId = (parsed as Record<string, unknown>).surfaceId
  return typeof surfaceId === 'string' && surfaceId ? (parsed as A2uiUserAction) : undefined
}

/** 历史行里的全部界面动作（按落库顺序），供会话 A2UI 播种已提交状态 */
export function collectUserActions(rows: readonly MessageView[]): A2uiUserAction[] {
  const actions: A2uiUserAction[] = []
  for (const row of rows) {
    const action = parseUserActionRow(row)
    if (action) actions.push(action)
  }
  return actions
}

/**
 * 把已提交动作的所选值写回画面数据模型的操作（刷新后卡片回填）：
 * 按 sourceComponentId 在画面组件树里找到该组件 action.context 的 @path 绑定，
 * 每个绑定的键生成一条官方 updateDataModel 操作；没有绑定（自由文本按钮等）的键跳过，无可回填返回空。
 */
export function submittedUpdateOperations(
  record: A2uiSurfaceRecord,
  action: A2uiUserAction,
): unknown[] {
  const bindings = actionBindingsOf(record, action.sourceComponentId)
  const operations: unknown[] = []
  for (const [key, value] of Object.entries(action.context)) {
    const path = pathOfBinding(bindings?.[key])
    if (!path) continue
    operations.push({
      version: '1.0',
      updateDataModel: { surfaceId: record.surfaceId, path, value },
    })
  }
  return operations
}

/**
 * 组件的 action.context（键 → {"@path": "/…"} 绑定表）。标准形状只有一种：
 * `action: { event: { name, context } }`——A2UI 1.0 schema（common_types 的 Action）唯一接受的形状，
 * 后端校验器也只放行它；平铺写法 `action: { name, context }` 会直接被后端拒绝，
 * 只存在于个别历史落库数据里，这里兼容平铺仅为刷新回放，不要在新链路依赖它。
 * 组件不存在或没有动作时返回 undefined。
 */
function actionBindingsOf(
  record: A2uiSurfaceRecord,
  sourceComponentId: string,
): Record<string, unknown> | undefined {
  for (const operation of record.operations) {
    if (!operation || typeof operation !== 'object') continue
    const createSurface = (operation as Record<string, unknown>).createSurface
    if (!createSurface || typeof createSurface !== 'object') continue
    const components = (createSurface as Record<string, unknown>).components
    if (!Array.isArray(components)) continue
    for (const component of components) {
      if (!component || typeof component !== 'object') continue
      const entry = component as Record<string, unknown>
      if (entry.id !== sourceComponentId) continue
      const action = entry.action
      if (!action || typeof action !== 'object') return undefined
      const actionBody = action as Record<string, unknown>
      const context =
        (actionBody.event && typeof actionBody.event === 'object'
          ? (actionBody.event as Record<string, unknown>).context
          : undefined) ?? actionBody.context
      return context && typeof context === 'object' ? (context as Record<string, unknown>) : undefined
    }
  }
  return undefined
}

/** 绑定值的 @path；不是字符串绑定的键（字面量等）返回 undefined，不回填 */
function pathOfBinding(binding: unknown): string | undefined {
  if (!binding || typeof binding !== 'object') return undefined
  const path = (binding as Record<string, unknown>)['@path']
  return typeof path === 'string' && path ? path : undefined
}

/**
 * 拦截操作符：A2UI 快照交给会话 A2UI（apply），并从下游流里去掉——
 * assistant-ui 的内置 A2UI 管线收到这类快照会按自家方言解析并合成 present 部件，
 * 接走之后它永远看不到，规范原样 1.0 也不受那个 reducer 影响。其余事件原样透传。
 */
export function interceptA2uiSnapshots(
  apply: (snapshot: ActivitySnapshotEvent) => void,
): OperatorFunction<BaseEvent, BaseEvent> {
  return (source) =>
    new Observable<BaseEvent>((subscriber) =>
      source.subscribe({
        next: (event) => {
          if (isA2uiSnapshot(event)) {
            apply(event)
            return
          }
          subscriber.next(event)
        },
        error: (error) => subscriber.error(error),
        complete: () => subscriber.complete(),
      }),
    )
}
