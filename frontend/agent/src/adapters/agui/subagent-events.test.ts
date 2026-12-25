import { describe, expect, it } from 'vitest'
import { EventType, type BaseEvent, type CustomEvent } from '@ag-ui/core'
import { of, toArray } from 'rxjs'
import { AGENT_SPAWN_TOOL, sourceSegment, translateSubagentEvents } from './subagent-events'

/** 构造一帧后端 CUSTOM 子事件（SubagentEventConverter 的 payload 形状，name 按官方常量） */
function subCustom(type: string, fields: Record<string, unknown> = {}): BaseEvent {
  const names: Record<string, string> = {
    AGENT_START: 'subagent.lifecycle',
    AGENT_END: 'subagent.lifecycle',
    THINKING_BLOCK_DELTA: 'subagent.thinking',
    TEXT_BLOCK_DELTA: 'subagent.text',
    TOOL_CALL_START: 'subagent.tool_call',
    TOOL_CALL_END: 'subagent.tool_call',
    TOOL_RESULT_END: 'subagent.tool_result',
  }
  return {
    type: EventType.CUSTOM,
    name: names[type] ?? 'subagent.other',
    value: { source: 'main/researcher/sub-1', type, ...fields },
  } as CustomEvent as unknown as BaseEvent
}

function spawnStart(toolCallId: string): BaseEvent {
  return { type: EventType.TOOL_CALL_START, toolCallId, toolCallName: AGENT_SPAWN_TOOL } as unknown as BaseEvent
}

async function run(events: BaseEvent[]): Promise<BaseEvent[]> {
  return of(...events)
    .pipe(translateSubagentEvents(), toArray())
    .toPromise() as Promise<BaseEvent[]>
}

describe('translateSubagentEvents', () => {
  it('完整一轮 spawn：CUSTOM 子事件改写成带 subagentRunId 的原生事件，原事件不下发', async () => {
    const output = await run([
      { type: EventType.RUN_STARTED } as unknown as BaseEvent,
      spawnStart('call-1'),
      subCustom('AGENT_START', { name: 'researcher', replyId: 'r1' }),
      subCustom('THINKING_BLOCK_DELTA', { delta: '先看' }),
      subCustom('THINKING_BLOCK_DELTA', { delta: '什么文件' }),
      subCustom('TEXT_BLOCK_DELTA', { delta: '结论：' }),
      subCustom('TOOL_CALL_START', { toolCallId: 't-1', toolName: 'read_file' }),
      subCustom('TOOL_CALL_END', { toolCallId: 't-1', toolName: 'read_file' }),
      subCustom('TOOL_RESULT_END', { toolCallId: 't-1', toolName: 'read_file', state: 'success' }),
      subCustom('TEXT_BLOCK_DELTA', { delta: '三点摘要' }),
      subCustom('AGENT_END', { replyId: 'r1' }),
      { type: EventType.TOOL_CALL_RESULT, toolCallId: 'call-1', content: '三点摘要' } as unknown as BaseEvent,
      { type: EventType.RUN_FINISHED } as unknown as BaseEvent,
    ])
    const types = output.map((event) => event.type)
    expect(types).toEqual([
      EventType.RUN_STARTED,
      EventType.TOOL_CALL_START,
      EventType.SUBAGENT_STARTED,
      EventType.REASONING_MESSAGE_START,
      EventType.REASONING_MESSAGE_CONTENT,
      EventType.REASONING_MESSAGE_CONTENT,
      EventType.TEXT_MESSAGE_START,
      EventType.TEXT_MESSAGE_CONTENT,
      EventType.TOOL_CALL_START,
      EventType.TOOL_CALL_END,
      EventType.TOOL_CALL_RESULT,
      EventType.TEXT_MESSAGE_CONTENT,
      EventType.REASONING_MESSAGE_END,
      EventType.TEXT_MESSAGE_END,
      EventType.SUBAGENT_FINISHED,
      EventType.TOOL_CALL_RESULT,
      EventType.RUN_FINISHED,
    ])

    const started = output[2] as unknown as Record<string, unknown>
    expect(started.subagentRunId).toBe('main/researcher/sub-1')
    expect(started.name).toBe('researcher')
    expect(started.parentToolCallId).toBe('call-1')

    // 思考/文本增量带作用域与块 id；子工具事件沿用子 toolCallId、工具名换槽位
    const reasoningStart = output[3] as unknown as Record<string, unknown>
    expect(reasoningStart.role).toBe('reasoning')
    const reasoning = output[4] as unknown as Record<string, unknown>
    expect(reasoning.messageId).toBe('main/researcher/sub-1#thinking')
    expect(reasoning.delta).toBe('先看')
    const subTool = output[8] as unknown as Record<string, unknown>
    expect(subTool.toolCallId).toBe('t-1')
    expect(subTool.toolCallName).toBe('read_file')
    const subResult = output[10] as unknown as Record<string, unknown>
    expect(subResult.content).toBe('')
    // TOOL_CALL_RESULT 的 messageId 是 schema 必填（@ag-ui/client zod 校验会拒缺）
    expect(subResult.messageId).toBe('main/researcher/sub-1#t-1-result')
  })

  it('认领不到 spawn 工具调用时整条 run 丢弃（避免作用域事件并进父消息）', async () => {
    const output = await run([
      subCustom('AGENT_START', { name: 'researcher' }),
      subCustom('TEXT_BLOCK_DELTA', { delta: '孤儿文本' }),
      subCustom('AGENT_END'),
    ])
    expect(output).toEqual([])
  })

  it('顺序多次 spawn 按 FIFO 认领各自 parentToolCallId', async () => {
    const second = 'main/researcher/sub-2'
    const output = await run([
      spawnStart('call-1'),
      subCustom('AGENT_START', { name: 'researcher' }),
      subCustom('AGENT_END'),
      { type: EventType.TOOL_CALL_RESULT, toolCallId: 'call-1', content: '' } as unknown as BaseEvent,
      spawnStart('call-2'),
      { ...subCustom('AGENT_START', { name: 'researcher' }), value: { source: second, type: 'AGENT_START', name: 'researcher' } } as unknown as BaseEvent,
      { type: EventType.TOOL_CALL_RESULT, toolCallId: 'call-2', content: '' } as unknown as BaseEvent,
    ])
    const started1 = output[1] as unknown as Record<string, unknown>
    const started2 = output.find(
      (event) => event.type === EventType.SUBAGENT_STARTED && (event as unknown as Record<string, unknown>).subagentRunId === second,
    ) as unknown as Record<string, unknown>
    expect(started1.parentToolCallId).toBe('call-1')
    expect(started2.parentToolCallId).toBe('call-2')
  })

  it('RUN_STARTED 重置归属状态；非 subagent 的 CUSTOM 与普通事件原样透传', async () => {
    const plainCustom = {
      type: EventType.CUSTOM,
      name: 'vendor.thing',
      value: { x: 1 },
    } as CustomEvent as unknown as BaseEvent
    const output = await run([
      spawnStart('call-1'),
      { type: EventType.RUN_STARTED } as unknown as BaseEvent,
      subCustom('AGENT_START', { name: 'researcher' }),
      plainCustom,
      { type: EventType.TEXT_MESSAGE_CONTENT, delta: '正文' } as unknown as BaseEvent,
    ])
    // RUN_STARTED 已清掉未决 spawn → AGENT_START 被丢弃；spawn 行本身与其余事件照常透传
    expect(output).toEqual([
      spawnStart('call-1'),
      { type: EventType.RUN_STARTED } as unknown as BaseEvent,
      plainCustom,
      { type: EventType.TEXT_MESSAGE_CONTENT, delta: '正文' } as unknown as BaseEvent,
    ])
  })

  it('sourceSegment 取路径段', () => {
    expect(sourceSegment('main/researcher/sub-1', 1)).toBe('researcher')
    expect(sourceSegment(undefined, 1)).toBeUndefined()
    expect(sourceSegment('a//c', 1)).toBeUndefined()
  })
})
