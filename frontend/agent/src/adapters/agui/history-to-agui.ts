import type { AgUiMessage } from '@assistant-ui/react-ag-ui'
import type { MessageView, ToolCallRecord } from '@/entities/message'
import { parseA2uiRecords } from '@/adapters/a2ui'

/**
 * 历史消息 → AG-UI 消息，供 fromAgUiMessages 转成 assistant-ui 的消息。
 * 只服务没有块序列的老数据（message_blocks 上线之前落库的行，入口见 replay-messages.ts）：
 * 先后顺序还原不出来，只能拍平成一条——
 * fromAgUiMessages 会把 reasoning 消息折进紧随其后的 assistant 消息，
 * 所以带思考过程的回复拆成两条：reasoning（thinking）在前，assistant（正文）在后。
 * 工具调用过程（tool_calls 表）是协议一等结构：assistant 行附上真实 toolCalls，
 * 有 result 的调用紧跟一条 tool 结果消息，无 result 的不发——部件无 result 就继承消息状态
 * （stopped → 已取消，completed → 等待确认），与实时一致。
 * 更早的老会话兼容：tool_calls 落库之前只有 messages.a2ui 的画面记录，按占位合成
 * （参数只有 surfaceId、结果写死「已显示画面 xxx」），画面恢复依赖它。
 * 回放后部件顺序是「思考在前、正文在中、工具在后」，本期接受（新数据不走这里）。
 */
export function toAgUiHistory(rows: readonly MessageView[]): AgUiMessage[] {
  const messages: AgUiMessage[] = []
  for (const row of rows) {
    if (row.role === 'user') {
      messages.push({ id: row.id, role: 'user', content: row.content })
      continue
    }
    if (row.thinking) {
      messages.push({ id: `${row.id}:reasoning`, role: 'reasoning', content: row.thinking })
    }
    const calls = row.toolCalls?.length ? row.toolCalls : legacyA2uiCalls(row.a2ui)
    if (calls.length === 0) {
      messages.push({ id: row.id, role: 'assistant', content: row.content })
      continue
    }
    messages.push({
      id: row.id,
      role: 'assistant',
      content: row.content,
      toolCalls: calls.map((call) => ({
        id: call.toolCallId,
        type: 'function' as const,
        function: { name: call.toolName, arguments: call.arguments ?? '' },
      })),
    })
    for (const call of calls) {
      // 只有拿到 result 才发 tool 消息：无 result 的部件无 result，继承消息状态
      if (call.result == null) continue
      messages.push({
        id: `${row.id}:tool:${call.toolCallId}`,
        role: 'tool',
        toolCallId: call.toolCallId,
        content: call.result,
      })
    }
  }
  return messages
}

/** 老会话回退：tool_calls 落库之前的画面记录按占位合成（surfaceId 参数 + 「已显示画面 xxx」结果） */
function legacyA2uiCalls(a2ui: string | null): ToolCallRecord[] {
  return parseA2uiRecords(a2ui).map((record) => ({
    toolCallId: record.toolCallId,
    toolName: record.toolName,
    // 画面内容在渲染器里按 surfaceId 恢复（sessionA2ui.replay），参数只是占位
    arguments: JSON.stringify({ surfaceId: record.surfaceId }),
    result: `已显示画面 ${record.surfaceId}`,
    startedAt: null,
    endedAt: null,
  }))
}
