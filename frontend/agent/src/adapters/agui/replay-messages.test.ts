import { describe, expect, it } from 'vitest'
import { fromAgUiMessages } from '@assistant-ui/react-ag-ui'
import { MESSAGE_KIND_USER_ACTION, type MessageView } from '@/entities/message'
import { toAgUiHistory } from './history-to-agui'
import { decorateReplay } from './replay-decoration'
import { toReplayMessages } from './replay-messages'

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

/** 改动之前的回放链路：整表 AG-UI 消息 → fromAgUiMessages → 装饰。老数据必须与它逐项相等 */
const replayBefore = (rows: MessageView[]) =>
  decorateReplay(fromAgUiMessages(toAgUiHistory(rows)), rows)

describe('toReplayMessages', () => {
  it('用户消息原样透传', () => {
    expect(toReplayMessages([row({ id: 'u1', role: 'user', content: '你好' })])).toEqual([
      { id: 'u1', role: 'user', content: '你好' },
    ])
  })

  it('用户操作消息经 metadata.custom.kind 带到渲染端（与实时 thread.append 的标记一致）', () => {
    expect(
      toReplayMessages([
        row({ id: 'u1', role: 'user', content: '已通过界面卡片提交（submit_cloze）：a1=C', kind: MESSAGE_KIND_USER_ACTION }),
      ]),
    ).toEqual([
      {
        id: 'u1',
        role: 'user',
        content: '已通过界面卡片提交（submit_cloze）：a1=C',
        metadata: { custom: { kind: MESSAGE_KIND_USER_ACTION } },
      },
    ])
  })

  it('有块序列的行走块序列路径：一轮还原成多条助手消息', () => {
    const items = toReplayMessages([
      row({ id: 'u1', role: 'user', content: '问' }),
      row({
        id: 'a1',
        role: 'assistant',
        content: '先看看答案',
        blocks: [
          { kind: 'reasoning', text: '想一', startedAt: 100, endedAt: 300, toolCallId: null },
          { kind: 'text', text: '先看看', startedAt: null, endedAt: null, toolCallId: null },
          { kind: 'reasoning', text: '想二', startedAt: 400, endedAt: 600, toolCallId: null },
          { kind: 'text', text: '答案', startedAt: null, endedAt: null, toolCallId: null },
        ],
      }),
    ])

    expect(items.map((item) => item.id)).toEqual(['u1', 'a1', 'a1:1'])
    expect(items.map((item) => item.role)).toEqual(['user', 'assistant', 'assistant'])
  })

  it('没有块序列的老数据保持拍平回放，与改动之前逐项相等', () => {
    const rows = [
      row({ id: 'u1', role: 'user', content: '问' }),
      row({
        id: 'a1',
        role: 'assistant',
        content: '先看看答案',
        thinking: '想一想',
        status: 'stopped',
        thinkingStartedAt: 100,
        thinkingEndedAt: null,
        toolCalls: [
          { toolCallId: 'c1', toolName: 'read_file', arguments: '{"path":"a.md"}', result: '内容', startedAt: 200, endedAt: 300 },
          { toolCallId: 'c2', toolName: 'bash', arguments: '{"command":"ls"}', result: null, startedAt: 310, endedAt: null },
        ],
      }),
      row({ id: 'u2', role: 'user', content: '再问' }),
      row({
        id: 'a2',
        role: 'assistant',
        content: '',
        status: 'completed',
        toolCalls: [{ toolCallId: 'ask', toolName: 'ask_user', arguments: '{}', result: null, startedAt: null, endedAt: null }],
        a2ui: JSON.stringify([
          { toolCallId: 'ask', toolName: 'ask_user', surfaceId: 'a2ui-abc', operations: [] },
        ]),
      }),
    ]

    expect(toReplayMessages(rows)).toEqual(replayBefore(rows))
  })

  it('逐行转换与整表一起转换等价：一行 assistant 的待折叠 reasoning 不会跨到下一行', () => {
    // 连续两行 assistant（中间没有 user）：画面动作触发的轮次就是这种形状
    const rows = [
      row({ id: 'a1', role: 'assistant', content: '选好点一下', thinking: '想一' }),
      row({ id: 'a2', role: 'assistant', content: '好的', thinking: '想二' }),
    ]

    expect(toReplayMessages(rows)).toEqual(replayBefore(rows))
  })

  it('同一个会话里新老数据共存：各走各的路径，顺序不变', () => {
    const items = toReplayMessages([
      row({ id: 'a-old', role: 'assistant', content: '老数据', thinking: '旧思考' }),
      row({
        id: 'a-new',
        role: 'assistant',
        content: '新数据',
        blocks: [
          { kind: 'reasoning', text: '想', startedAt: null, endedAt: null, toolCallId: null },
          { kind: 'text', text: '新数据', startedAt: null, endedAt: null, toolCallId: null },
        ],
      }),
    ])

    expect(items.map((item) => item.id)).toEqual(['a-old', 'a-new'])
    // 老数据：整轮的思考起止（这里没有）注入唯一一个思考部件；新数据：块自带的耗时
    expect(items[0].content).toEqual([
      expect.objectContaining({ type: 'reasoning', text: '旧思考' }),
      expect.objectContaining({ type: 'text', text: '老数据' }),
    ])
    expect(items[1].content).toEqual([
      { type: 'reasoning', text: '想' },
      { type: 'text', text: '新数据' },
    ])
  })
})
