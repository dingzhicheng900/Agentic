import { describe, expect, it } from 'vitest'
import { fromAgUiMessages } from '@assistant-ui/react-ag-ui'
import type { MessageView, ToolCallRecord } from '@/entities/message'
import { toAgUiHistory } from './history-to-agui'

const row = (
  partial: Pick<MessageView, 'id' | 'role' | 'content'> & Partial<MessageView>,
): MessageView => ({
  kind: null,
  thinking: null,
  a2ui: null,
  status: null,
  toolCalls: null,
  blocks: null,
  thinkingStartedAt: null,
  thinkingEndedAt: null,
  createdAt: 0,
  ...partial,
})

const toolCall = (partial: Pick<ToolCallRecord, 'toolCallId'> & Partial<ToolCallRecord>): ToolCallRecord => ({
  toolName: 'read_file',
  arguments: '{"path":"a.md"}',
  result: null,
  startedAt: 1000,
  endedAt: 1500,
  ...partial,
})

describe('toAgUiHistory', () => {
  it('用户消息原样映射，不产生 reasoning', () => {
    expect(toAgUiHistory([row({ id: 'u1', role: 'user', content: '你好' })])).toEqual([
      { id: 'u1', role: 'user', content: '你好' },
    ])
  })

  it('带思考过程的助手消息拆成 reasoning + assistant 两条', () => {
    expect(
      toAgUiHistory([
        row({ id: 'a1', role: 'assistant', content: '你好！', thinking: '想一想' }),
      ]),
    ).toEqual([
      { id: 'a1:reasoning', role: 'reasoning', content: '想一想' },
      { id: 'a1', role: 'assistant', content: '你好！' },
    ])
  })

  it('没有思考过程的助手消息只有正文', () => {
    expect(toAgUiHistory([row({ id: 'a2', role: 'assistant', content: '直接回答' })])).toEqual([
      { id: 'a2', role: 'assistant', content: '直接回答' },
    ])
  })

  it('保持历史顺序', () => {
    const messages = toAgUiHistory([
      row({ id: 'u1', role: 'user', content: '问' }),
      row({ id: 'a1', role: 'assistant', content: '答' }),
      row({ id: 'u2', role: 'user', content: '再问' }),
    ])
    expect(messages.map((message) => message.id)).toEqual(['u1', 'a1', 'u2'])
  })

  it('映射结果能被 fromAgUiMessages 折成带 reasoning part 的助手消息', () => {
    // 这是与 assistant-ui 的真实集成点：reasoning 消息要被折进紧随其后的 assistant 消息
    const messages = fromAgUiMessages(
      toAgUiHistory([
        row({ id: 'u1', role: 'user', content: '问' }),
        row({ id: 'a1', role: 'assistant', content: '你好！', thinking: '想一想' }),
      ]),
    )

    expect(messages).toHaveLength(2)
    expect(messages[1].role).toBe('assistant')
    expect(messages[1].content).toEqual([
      expect.objectContaining({ type: 'reasoning', text: '想一想' }),
      expect.objectContaining({ type: 'text', text: '你好！' }),
    ])
  })

  it('带 A2UI 画面的助手消息附上 toolCalls 与紧随的 tool 结果', () => {
    const record = {
      toolCallId: 'call_1',
      toolName: 'ask_user',
      surfaceId: 'a2ui-abc',
      operations: [{ version: '1.0', createSurface: { surfaceId: 'a2ui-abc' } }],
    }
    const messages = toAgUiHistory([
      row({ id: 'a1', role: 'assistant', content: '选好点一下。', a2ui: JSON.stringify([record]) }),
    ])

    expect(messages).toEqual([
      {
        id: 'a1',
        role: 'assistant',
        content: '选好点一下。',
        toolCalls: [
          {
            id: 'call_1',
            type: 'function',
            function: { name: 'ask_user', arguments: JSON.stringify({ surfaceId: 'a2ui-abc' }) },
          },
        ],
      },
      { id: 'a1:tool:call_1', role: 'tool', toolCallId: 'call_1', content: '已显示画面 a2ui-abc' },
    ])
  })

  it('回放的 toolCalls 能被 fromAgUiMessages 转成工具调用部件', () => {
    const record = {
      toolCallId: 'call_9',
      toolName: 'render_a2ui',
      surfaceId: 'a2ui-xyz',
      operations: [],
    }
    const messages = fromAgUiMessages(
      toAgUiHistory([row({ id: 'a2', role: 'assistant', content: '', a2ui: JSON.stringify([record]) })]),
    )
    // 工具调用部件在线程里有位置，A2uiSurfacePart 才有挂载点
    expect(messages[0].content).toEqual([
      expect.objectContaining({ type: 'tool-call', toolCallId: 'call_9', toolName: 'render_a2ui' }),
    ])
  })

  it('真实 toolCalls：附参数原文，有 result 的调用紧跟 tool 结果消息', () => {
    const messages = toAgUiHistory([
      row({
        id: 'a1',
        role: 'assistant',
        content: '读完了。',
        toolCalls: [
          toolCall({ toolCallId: 'call_1', toolName: 'read_file', result: '文件内容' }),
          toolCall({ toolCallId: 'call_2', toolName: 'bash', arguments: '{"command":"ls"}' }),
        ],
      }),
    ])

    expect(messages).toEqual([
      {
        id: 'a1',
        role: 'assistant',
        content: '读完了。',
        toolCalls: [
          { id: 'call_1', type: 'function', function: { name: 'read_file', arguments: '{"path":"a.md"}' } },
          { id: 'call_2', type: 'function', function: { name: 'bash', arguments: '{"command":"ls"}' } },
        ],
      },
      // 只有拿到 result 的调用才有 tool 消息
      { id: 'a1:tool:call_1', role: 'tool', toolCallId: 'call_1', content: '文件内容' },
    ])
  })

  it('真实 toolCalls 优先于 a2ui 占位（新数据两样都有时不再合成占位）', () => {
    const record = {
      toolCallId: 'call_5',
      toolName: 'ask_user',
      surfaceId: 'a2ui-abc',
      operations: [],
    }
    const messages = toAgUiHistory([
      row({
        id: 'a3',
        role: 'assistant',
        content: '',
        a2ui: JSON.stringify([record]),
        toolCalls: [toolCall({ toolCallId: 'call_5', toolName: 'ask_user', result: null })],
      }),
    ])
    expect(messages).toEqual([
      {
        id: 'a3',
        role: 'assistant',
        content: '',
        toolCalls: [{ id: 'call_5', type: 'function', function: { name: 'ask_user', arguments: '{"path":"a.md"}' } }],
      },
      // 无 result 不发 tool 消息：回放按「等待确认」呈现
    ])
  })

  it('真实 toolCalls 的部件能被 fromAgUiMessages 转换，无 result 的继承消息状态', () => {
    const messages = fromAgUiMessages(
      toAgUiHistory([
        row({
          id: 'a4',
          role: 'assistant',
          content: '',
          toolCalls: [toolCall({ toolCallId: 'call_7', toolName: 'bash', result: null })],
        }),
      ]),
    )
    expect(messages[0].content).toEqual([
      expect.objectContaining({ type: 'tool-call', toolCallId: 'call_7', toolName: 'bash' }),
    ])
    // 部件上没有烘焙的 result
    expect(messages[0].content[0]).not.toHaveProperty('result')
  })
})
