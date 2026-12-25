import { describe, expect, it } from 'vitest'
import { ExportedMessageRepository } from '@assistant-ui/react'
import type { MessageStatus, ThreadMessageLike } from '@assistant-ui/react'
import { fromAgUiMessages } from '@assistant-ui/react-ag-ui'
import type { MessageBlock, MessageView, ToolCallRecord } from '@/entities/message'
import { toAgUiHistory } from './history-to-agui'
import { decorateReplay } from './replay-decoration'
import { blocksToMessages } from './blocks-to-messages'

const row = (partial: Partial<MessageView> = {}): MessageView => ({
  id: 'a1',
  role: 'assistant',
  content: '',
  kind: null,
  thinking: null,
  a2ui: null,
  status: 'completed',
  toolCalls: null,
  blocks: null,
  thinkingStartedAt: null,
  thinkingEndedAt: null,
  createdAt: 0,
  ...partial,
})

const reasoning = (text: string, startedAt: number | null = null, endedAt: number | null = null): MessageBlock => ({
  kind: 'reasoning',
  text,
  startedAt,
  endedAt,
  toolCallId: null,
})

const text = (value: string): MessageBlock => ({ kind: 'text', text: value, startedAt: null, endedAt: null, toolCallId: null })

const tool = (toolCallId: string): MessageBlock => ({
  kind: 'tool',
  text: null,
  startedAt: null,
  endedAt: null,
  toolCallId,
})

const call = (partial: Pick<ToolCallRecord, 'toolCallId'> & Partial<ToolCallRecord>): ToolCallRecord => ({
  toolName: 'execute',
  arguments: '{"command":"ls"}',
  result: 'ok',
  startedAt: 1000,
  endedAt: 1500,
  ...partial,
})

/** 给这些工具调用配上记录：块只记 id，参数 / 结果 / 耗时在 toolCalls 里 */
const callsFor = (...ids: string[]): ToolCallRecord[] => ids.map((toolCallId) => call({ toolCallId }))

/** 每条消息的骨架：部件类型序列（r 思考 / t 正文 / c 工具调用），正文带前 6 个字 */
const skeleton = (items: readonly ThreadMessageLike[]) =>
  items.map((item) =>
    (item.content as readonly { type: string; text?: string; toolCallId?: string }[]).map((part) => {
      if (part.type === 'reasoning') return `r(${part.text})`
      if (part.type === 'tool-call') return `c(${part.toolCallId})`
      return `t(${part.text})`
    }),
  )

describe('blocksToMessages：消息拆分与实时同构', () => {
  it('单段正文：一条消息，思考在前、正文在后', () => {
    const items = blocksToMessages(row({ blocks: [reasoning('想一想'), text('你好！')] }))

    expect(items).toHaveLength(1)
    expect(items[0].id).toBe('a1')
    expect(skeleton(items)).toEqual([['r(想一想)', 't(你好！)']])
  })

  it('多步轮次：每段新正文另起一条消息，上一条末尾的思考随正文带走；没有正文的步骤留在原消息里', () => {
    // 形状取自一次真实运行：4 个步骤各说一句话再调工具，第 4 条消息里连着几轮「思考 → 工具」
    const items = blocksToMessages(
      row({
        toolCalls: callsFor('c1', 'c2', 'c3', 'c4', 'c5', 'c6', 'c7', 'c8', 'c9', 'c10'),
        blocks: [
          reasoning('想一'), text('先看看'), tool('c1'), tool('c2'),
          reasoning('想二'), text('再看看'), tool('c3'), tool('c4'),
          reasoning('想三'), text('还看看'), tool('c5'), tool('c6'),
          reasoning('想四'), text('继续看'), tool('c7'), tool('c8'),
          reasoning('想五'), tool('c9'), tool('c10'),
          reasoning('想六'), text('最终答案'),
        ],
      }),
    )

    expect(skeleton(items)).toEqual([
      ['r(想一)', 't(先看看)', 'c(c1)', 'c(c2)'],
      ['r(想二)', 't(再看看)', 'c(c3)', 'c(c4)'],
      ['r(想三)', 't(还看看)', 'c(c5)', 'c(c6)'],
      ['r(想四)', 't(继续看)', 'c(c7)', 'c(c8)', 'r(想五)', 'c(c9)', 'c(c10)'],
      ['r(想六)', 't(最终答案)'],
    ])
    // 同一行拆出的消息 id 不得重复：第一条用行 id，其余加序号
    expect(items.map((item) => item.id)).toEqual(['a1', 'a1:1', 'a1:2', 'a1:3', 'a1:4'])
    expect(items.every((item) => item.role === 'assistant')).toBe(true)
  })

  it('本轮第一段正文不拆：开头只有思考与工具时，正文接在同一条消息后面', () => {
    const items = blocksToMessages(row({ toolCalls: callsFor('c1'), blocks: [reasoning('想'), tool('c1'), text('答案')] }))

    expect(skeleton(items)).toEqual([['r(想)', 'c(c1)', 't(答案)']])
  })

  it('全是空白的正文块只当分界：照常另起一条消息，经 fromArray 后不留正文部件', () => {
    const items = blocksToMessages(
      row({
        toolCalls: callsFor('c1', 'c2'),
        blocks: [reasoning('想一'), text('先看看'), tool('c1'), text(' \n\n '), reasoning('想二'), tool('c2')],
      }),
    )

    expect(skeleton(items)).toEqual([['r(想一)', 't(先看看)', 'c(c1)'], ['t( \n\n )', 'r(想二)', 'c(c2)']])
    const repository = ExportedMessageRepository.fromArray(items)
    const contents = repository.messages.map(({ message }) =>
      message.role === 'assistant' ? message.content.map((part) => part.type) : null,
    )
    expect(contents).toEqual([
      ['reasoning', 'text', 'tool-call'],
      ['reasoning', 'tool-call'],
    ])
  })

  it('没有思考夹在中间时，前后两条消息各归各的', () => {
    const items = blocksToMessages(
      row({ toolCalls: callsFor('c1', 'c2'), blocks: [text('上句'), tool('c1'), tool('c2'), text('下句')] }),
    )

    expect(skeleton(items)).toEqual([['t(上句)', 'c(c1)', 'c(c2)'], ['t(下句)']])
  })
})

describe('blocksToMessages：耗时', () => {
  it('每个思考块带自己的起止时间，不共用整轮的第一个', () => {
    const items = blocksToMessages(
      row({
        blocks: [reasoning('想一', 100, 350), text('先看看'), tool('c1'), reasoning('想二', 900, null), text('答案')],
        toolCalls: [call({ toolCallId: 'c1', startedAt: 400, endedAt: 800 })],
      }),
    )
    const parts = items.flatMap((item) => item.content as readonly Record<string, unknown>[])

    expect(parts.map((part) => part.timing)).toEqual([
      { startedAt: 100, completedAt: 350 },
      undefined,
      { startedAt: 400, completedAt: 800 },
      // 思考中被中断：只有 startedAt
      { startedAt: 900 },
      undefined,
    ])
  })

  it('没有起止时间的块不带 timing', () => {
    const items = blocksToMessages(row({ blocks: [reasoning('想'), tool('c1')], toolCalls: [call({ toolCallId: 'c1', startedAt: null, endedAt: null })] }))
    const parts = items[0].content as readonly Record<string, unknown>[]

    expect(parts.every((part) => !('timing' in part))).toBe(true)
  })
})

describe('blocksToMessages：工具调用部件', () => {
  it('与老路径（fromAgUiMessages + decorateReplay）对同一条工具调用产出的部件完全一致', () => {
    const calls = [
      call({ toolCallId: 'c1', toolName: 'read_file', arguments: '{"path":"a.md"}', result: '{"lines":3}' }),
      call({ toolCallId: 'c2', toolName: 'bash', arguments: '不是 JSON', result: '纯文本结果' }),
    ]
    const fromBlocks = blocksToMessages(row({ content: '', toolCalls: calls, blocks: [tool('c1'), tool('c2')] }))[0]
      .content as readonly Record<string, unknown>[]
    const legacyRow = row({ content: '', toolCalls: calls })
    const legacy = decorateReplay(fromAgUiMessages(toAgUiHistory([legacyRow])), [legacyRow])[0]
      .content as readonly Record<string, unknown>[]

    // unstable_toolMessageId 是老路径为「导出回 AG-UI」合成的工具结果消息 id，只在导出时用；
    // 本项目请求只带本轮、不导出历史，新路径不带它。除此之外两边逐字段相同
    expect(fromBlocks).toEqual(legacy.map(({ unstable_toolMessageId: _omitted, ...part }) => part))
    // 参数原文照带、能解析成对象才给 args、结果是 JSON 就解析、耗时进 timing、不带 isError
    expect(fromBlocks[0]).toEqual({
      type: 'tool-call',
      toolCallId: 'c1',
      toolName: 'read_file',
      argsText: '{"path":"a.md"}',
      args: { path: 'a.md' },
      result: { lines: 3 },
      timing: { startedAt: 1000, completedAt: 1500 },
    })
    expect(fromBlocks[1]).toMatchObject({ toolCallId: 'c2', argsText: '不是 JSON', result: '纯文本结果' })
    expect(fromBlocks[1]).not.toHaveProperty('args')
    expect(fromBlocks[0]).not.toHaveProperty('isError')
  })

  it('没出结果的调用不带 result（部件继承消息状态：已取消 / 等待确认）', () => {
    const items = blocksToMessages(row({ toolCalls: [call({ toolCallId: 'c1', result: null })], blocks: [tool('c1')] }))

    expect(items[0].content[0]).not.toHaveProperty('result')
  })

  it('块指向的工具调用不在时跳过，不留悬空部件', () => {
    const items = blocksToMessages(row({ blocks: [reasoning('想'), tool('c-missing'), text('答')] }))

    expect(skeleton(items)).toEqual([['r(想)', 't(答)']])
  })
})

describe('blocksToMessages：消息状态', () => {
  const statuses = (items: readonly ThreadMessageLike[]) => items.map((item) => item.status?.type ?? '(auto)')

  it('被中断只落在最后一条：前面的消息在下一段正文开始时就已完成', () => {
    const items = blocksToMessages(
      row({
        status: 'stopped',
        blocks: [reasoning('想一'), text('先看看'), tool('c1'), reasoning('想二'), text('半截')],
        toolCalls: [call({ toolCallId: 'c1' })],
      }),
    )

    expect(statuses(items)).toEqual(['(auto)', 'incomplete'])
    expect(items[1].status).toEqual({ type: 'incomplete', reason: 'cancelled' } satisfies MessageStatus)
  })

  it('出错同理标 incomplete/error', () => {
    const items = blocksToMessages(row({ status: 'error', blocks: [reasoning('想'), text('先看看'), reasoning('想二'), text('半截')] }))

    expect(items[1].status).toEqual({ type: 'incomplete', reason: 'error' })
  })

  it('前面的消息还有没出结果的工具调用：被中断时它跟着本轮一起标中断', () => {
    const items = blocksToMessages(
      row({
        status: 'stopped',
        blocks: [reasoning('想一'), text('先看看'), tool('c1'), reasoning('想二'), text('半截')],
        toolCalls: [call({ toolCallId: 'c1', result: null, endedAt: null })],
      }),
    )

    expect(statuses(items)).toEqual(['incomplete', 'incomplete'])
  })

  it('正常完成的轮次不设状态，交给 fromArray 兜底', () => {
    const items = blocksToMessages(row({ blocks: [reasoning('想'), text('答')] }))

    expect(items[0].status).toBeUndefined()
  })

  it('ask_user 等待回答：没出结果的工具调用经 fromArray 呈现 requires-action', () => {
    const items = blocksToMessages(
      row({
        blocks: [reasoning('想'), text('选一个'), tool('ask')],
        toolCalls: [call({ toolCallId: 'ask', toolName: 'ask_user', arguments: '{}', result: null })],
      }),
    )
    const repository = ExportedMessageRepository.fromArray(items)

    // auto status 带 Symbol(autoStatus) 内部标记，只比对可读字段
    expect(repository.messages).toHaveLength(1)
    expect(repository.messages[0].message.status).toMatchObject({ type: 'requires-action', reason: 'tool-calls' })
  })

  it('验证门：拆出的多条消息经 fromArray 后条数、顺序与状态都还在', () => {
    const items = blocksToMessages(
      row({ status: 'stopped', blocks: [reasoning('想一'), text('先看看'), tool('c1'), reasoning('想二'), text('半截')], toolCalls: [call({ toolCallId: 'c1' })] }),
    )
    const repository = ExportedMessageRepository.fromArray(items)

    expect(repository.messages.map(({ message }) => message.id)).toEqual(['a1', 'a1:1'])
    expect(repository.messages[0].message.status).toMatchObject({ type: 'complete' })
    expect(repository.messages[1].message.status).toEqual({ type: 'incomplete', reason: 'cancelled' })
  })
})
