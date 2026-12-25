/**
 * 后端 DTO 的 TS 镜像：镜像 agent/webagent/src/main/java/com/dzc/webagent/model/MessageView.java；改后端要同步这里。
 */

/** 本轮结束状态（messages.status）：null = 老数据，视为 completed */
export type MessageStatus = 'completed' | 'stopped' | 'error' | null

/**
 * 消息类型标记（messages.kind）：user_action = 用户操作消息（A2UI 界面卡片动作的展示层记录，
 * 前端渲染为系统操作条）；null = 普通消息（老数据）。与后端 Message.KIND_USER_ACTION 镜像。
 */
export type MessageKind = 'user_action' | null

export const MESSAGE_KIND_USER_ACTION: Exclude<MessageKind, null> = 'user_action'

/** 一次工具调用的过程记录（tool_calls 表，ToolCallView 的镜像）；seq 只在后端排序用，不外露 */
export interface ToolCallRecord {
  toolCallId: string
  toolName: string
  arguments: string | null
  result: string | null
  startedAt: number | null
  endedAt: number | null
}

/**
 * 一轮回复里的一个块（message_blocks 表，MessageBlockView 的镜像）：思考 / 正文 / 工具调用按出现顺序排列。
 * 一轮回复在实时视图里是「多条助手消息 × 有序部件」，回放按它还原；seq 只在后端排序用，不外露。
 */
export type MessageBlockKind = 'reasoning' | 'text' | 'tool'

export interface MessageBlock {
  kind: MessageBlockKind
  /** 思考 / 正文全文；工具调用块为 null。全是空白的正文块不渲染，但回放按它还原消息分界 */
  text: string | null
  /** 思考起止时间，毫秒；非思考块为 null，思考中被中断时 endedAt 为 null */
  startedAt: number | null
  endedAt: number | null
  /** 工具调用块对应的 toolCalls 里的 toolCallId；其余为 null */
  toolCallId: string | null
}

/** thinking / a2ui / toolCalls / blocks 为 null 表示该轮没有思考过程 / 没有画面 / 没有工具调用 / 是没有块记录的老数据；历史由后端按 createdAt 升序返回 */
export type MessageView = {
  id: string
  role: 'user' | 'assistant'
  content: string
  /** 消息类型标记：user_action 用户操作消息；null 普通消息（老数据） */
  kind: MessageKind
  thinking: string | null
  /** A2UI 数据：assistant 行为本轮画面记录 JSON 数组（[{toolCallId,toolName,surfaceId,operations}]），
   * user_action 行为动作对象 JSON，其余为 null。协议细节归 adapters/a2ui 解析，这里只镜像字符串字段 */
  a2ui: string | null
  /** 本轮结束状态：completed | stopped | error；null（老数据）视为 completed */
  status: MessageStatus
  /** 该轮全部工具调用过程（按启动序），无工具调用为 null */
  toolCalls: ToolCallRecord[] | null
  /** 该轮回复的有序块序列；message_blocks 上线之前的老数据为 null，回放退回拍平形态 */
  blocks: MessageBlock[] | null
  /** 思考开始时间，毫秒；无思考为 null */
  thinkingStartedAt: number | null
  /** 思考结束时间，毫秒；思考中被中断为 null */
  thinkingEndedAt: number | null
  createdAt: number
}
