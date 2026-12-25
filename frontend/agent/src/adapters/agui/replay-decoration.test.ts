import { describe, expect, it } from 'vitest'
import { ExportedMessageRepository } from '@assistant-ui/react'
import { fromAgUiMessages } from '@assistant-ui/react-ag-ui'
import type { MessageView } from '@/entities/message'
import { toAgUiHistory } from './history-to-agui'
import { decorateReplay } from './replay-decoration'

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

const replay = (rows: MessageView[]) =>
  decorateReplay(fromAgUiMessages(toAgUiHistory(rows)), rows)

describe('decorateReplay：状态注入', () => {
  it('stopped → incomplete/cancelled（StoppedMarker 与「已取消」的渲染条件）', () => {
    const items = replay([row({ id: 'a1', role: 'assistant', content: '半截', status: 'stopped' })])
    expect(items[0].status).toEqual({ type: 'incomplete', reason: 'cancelled' })
  })

  it('error → incomplete/error', () => {
    const items = replay([row({ id: 'a1', role: 'assistant', content: '半截', status: 'error' })])
    expect(items[0].status).toEqual({ type: 'incomplete', reason: 'error' })
  })

  it('completed 与老数据（null）不覆写：装饰器不碰无标记消息的状态', () => {
    // fromAgUiMessages 不给普通消息设 status（auto status 由 fromArray 兜底算），装饰器也不该碰它
    expect(replay([row({ id: 'a1', role: 'assistant', content: '答', status: 'completed' })])[0].status)
      .toBeUndefined()
    expect(replay([row({ id: 'a1', role: 'assistant', content: '答' })])[0].status)
      .toBeUndefined()
  })

  it('ask_user 等待呈现 requires-action：无 result 部件的 auto status 经 fromArray 收下', () => {
    const repository = ExportedMessageRepository.fromArray(
      replay([
        row({
          id: 'a1',
          role: 'assistant',
          content: '',
          status: 'completed',
          toolCalls: [
            { toolCallId: 'call_1', toolName: 'ask_user', arguments: '{}', result: null, startedAt: null, endedAt: null },
          ],
        }),
      ]),
    )
    // auto status 带 Symbol(autoStatus) 内部标记，只比对可读字段
    expect(repository.messages[0].message.status).toMatchObject({
      type: 'requires-action',
      reason: 'tool-calls',
    })
  })

  it('验证门：status 经 ExportedMessageRepository.fromArray 传导到呈现', () => {
    // 之前标注 unstable_status 语义存疑——实测 ThreadMessageLike.status 被 fromArray 收下
    const repository = ExportedMessageRepository.fromArray(
      replay([row({ id: 'a1', role: 'assistant', content: '半截', status: 'stopped' })]),
    )
    expect(repository.messages[0].message.status).toEqual({ type: 'incomplete', reason: 'cancelled' })
  })

  it('user 消息不受影响（status 也不允许挂上）', () => {
    const items = replay([
      row({ id: 'u1', role: 'user', content: '问', status: 'stopped' }),
      row({ id: 'a1', role: 'assistant', content: '答', status: 'stopped' }),
    ])
    expect(items[0]).toEqual({ id: 'u1', role: 'user', content: '问' })
    expect(items[1].status).toEqual({ type: 'incomplete', reason: 'cancelled' })
  })

  it('不改动输入对象（不可变拷贝）', () => {
    const input = fromAgUiMessages(
      toAgUiHistory([row({ id: 'a1', role: 'assistant', content: '半截', status: 'stopped' })]),
    )
    decorateReplay(input, [row({ id: 'a1', role: 'assistant', content: '半截', status: 'stopped' })])
    expect(input[0].status).not.toEqual({ type: 'incomplete', reason: 'cancelled' })
  })
})

describe('decorateReplay：timing 注入', () => {
  const toolRow = (partial: Partial<MessageView>): MessageView =>
    row({
      id: 'a1',
      role: 'assistant',
      content: '',
      status: 'completed',
      thinkingStartedAt: null,
      thinkingEndedAt: null,
      ...partial,
    })

  it('tool-call part 注入 startedAt / completedAt', () => {
    const items = replay([
      toolRow({
        toolCalls: [
          {
            toolCallId: 'call_1',
            toolName: 'read_file',
            arguments: '{}',
            result: 'r',
            startedAt: 1000,
            endedAt: 1500,
          },
        ],
      }),
    ])
    expect(items[0].content).toEqual([
      expect.objectContaining({ type: 'tool-call', timing: { startedAt: 1000, completedAt: 1500 } }),
    ])
  })

  it('endedAt 为空只有 startedAt（被中断的调用，completedAt 留空给「已取消」分支）', () => {
    const items = replay([
      toolRow({
        status: 'stopped',
        toolCalls: [
          { toolCallId: 'call_1', toolName: 'bash', arguments: '{}', result: null, startedAt: 1000, endedAt: null },
        ],
      }),
    ])
    expect(items[0].content).toEqual([
      expect.objectContaining({ type: 'tool-call', timing: { startedAt: 1000 } }),
    ])
  })

  it('startedAt 为空不注入 timing（老数据）', () => {
    const items = replay([
      toolRow({
        toolCalls: [
          { toolCallId: 'call_1', toolName: 'bash', arguments: '{}', result: 'r', startedAt: null, endedAt: null },
        ],
      }),
    ])
    expect(items[0].content[0]).not.toHaveProperty('timing')
  })

  it('reasoning part 注入思考起止（回放显示思考耗时）', () => {
    const items = replay([
      toolRow({ thinking: '想一想', thinkingStartedAt: 500, thinkingEndedAt: 900 }),
    ])
    expect(items[0].content).toEqual([
      expect.objectContaining({ type: 'reasoning', timing: { startedAt: 500, completedAt: 900 } }),
    ])
  })

  it('思考中被中断：只有 startedAt', () => {
    const items = replay([
      toolRow({ status: 'stopped', thinking: '想一想', thinkingStartedAt: 500, thinkingEndedAt: null }),
    ])
    expect(items[0].content).toEqual([
      expect.objectContaining({ type: 'reasoning', timing: { startedAt: 500 } }),
    ])
  })

  it('无思考无工具的消息不注入，content 引用不变', () => {
    const items = replay([toolRow({ content: '纯文本回复' })])
    expect(items[0].content).toEqual([{ type: 'text', text: '纯文本回复' }])
  })
})
