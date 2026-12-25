import { describe, expect, it } from 'vitest'
import { EventType, type BaseEvent, type CustomEvent } from '@ag-ui/core'
import { of, toArray } from 'rxjs'
import { A2A_PROGRESS_EVENT, translateA2aProgress } from './a2a-progress'

function progress(fields: Record<string, unknown>): BaseEvent {
  return {
    type: EventType.CUSTOM,
    name: A2A_PROGRESS_EVENT,
    value: { toolCallId: 'call-1', agent: 'express-agent', ...fields },
  } as CustomEvent as unknown as BaseEvent
}

async function run(events: BaseEvent[]): Promise<BaseEvent[]> {
  return of(...events)
    .pipe(translateA2aProgress(), toArray())
    .toPromise() as Promise<BaseEvent[]>
}

describe('translateA2aProgress', () => {
  it('思考 + 正文增量翻译成嵌套作用域事件，工具结果到达时收尾且原 CUSTOM 不下发', async () => {
    const output = await run([
      { type: EventType.RUN_STARTED } as unknown as BaseEvent,
      { type: EventType.TOOL_CALL_START, toolCallId: 'call-1', toolCallName: 'a2a_delegate' } as unknown as BaseEvent,
      progress({ channel: 'reasoning', delta: '先查单号' }),
      progress({ channel: 'reasoning', delta: '轨迹。' }),
      progress({ channel: 'answer', delta: '顺丰速运' }),
      progress({ channel: 'answer', delta: '已签收。' }),
      { type: EventType.TOOL_CALL_RESULT, toolCallId: 'call-1', content: '顺丰速运已签收。' } as unknown as BaseEvent,
      { type: EventType.RUN_FINISHED } as unknown as BaseEvent,
    ])

    expect(output.map((event) => event.type)).toEqual([
      EventType.RUN_STARTED,
      EventType.TOOL_CALL_START,
      EventType.SUBAGENT_STARTED,
      EventType.REASONING_MESSAGE_START,
      EventType.REASONING_MESSAGE_CONTENT,
      EventType.REASONING_MESSAGE_CONTENT,
      EventType.TEXT_MESSAGE_START,
      EventType.TEXT_MESSAGE_CONTENT,
      EventType.TEXT_MESSAGE_CONTENT,
      EventType.REASONING_MESSAGE_END,
      EventType.TEXT_MESSAGE_END,
      EventType.SUBAGENT_FINISHED,
      EventType.TOOL_CALL_RESULT,
      EventType.RUN_FINISHED,
    ])

    const started = output[2] as unknown as Record<string, unknown>
    expect(started.subagentRunId).toBe('a2a:call-1')
    expect(started.parentToolCallId).toBe('call-1')
    expect(started.name).toBe('express-agent')

    const reasoningStart = output[3] as unknown as Record<string, unknown>
    expect(reasoningStart.role).toBe('reasoning')
    expect(reasoningStart.messageId).toBe('a2a:call-1#reasoning')
    const answer = output[7] as unknown as Record<string, unknown>
    expect(answer.messageId).toBe('a2a:call-1#text')
    expect(answer.delta).toBe('顺丰速运')
  })

  it('工具结果与轮次结束时补全未关闭的块；未知 CUSTOM 与普通事件原样透传', async () => {
    const vendorCustom = {
      type: EventType.CUSTOM,
      name: 'vendor.thing',
      value: { x: 1 },
    } as CustomEvent as unknown as BaseEvent
    const output = await run([
      progress({ toolCallId: 'call-2', channel: 'answer', delta: '半截' }),
      vendorCustom,
      { type: EventType.RUN_ERROR, message: 'boom' } as unknown as BaseEvent,
    ])
    expect(output.map((event) => event.type)).toEqual([
      EventType.SUBAGENT_STARTED,
      EventType.TEXT_MESSAGE_START,
      EventType.TEXT_MESSAGE_CONTENT,
      vendorCustom.type,
      EventType.TEXT_MESSAGE_END,
      EventType.SUBAGENT_FINISHED,
      EventType.RUN_ERROR,
    ])
  })

  it('缺少 toolCallId 或 delta 的进度事件直接丢弃，不产生空消息', async () => {
    const output = await run([
      progress({ toolCallId: '', channel: 'answer', delta: 'x' }),
      progress({ channel: 'answer', delta: '' }),
    ])
    expect(output).toEqual([])
  })
})
