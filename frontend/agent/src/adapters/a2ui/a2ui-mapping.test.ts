import { describe, expect, it, vi } from 'vitest'
import { Observable, of } from 'rxjs'
import { toArray } from 'rxjs/operators'
import { EventType, type ActivitySnapshotEvent, type BaseEvent } from '@ag-ui/core'
import { MESSAGE_KIND_USER_ACTION, type MessageView } from '@/entities/message'
import {
  A2UI_ACTIVITY_TYPE,
  collectUserActions,
  interceptA2uiSnapshots,
  isA2uiSnapshot,
  operationsSurfaceId,
  parseA2uiRecords,
  parseUserActionRow,
  snapshotOperations,
  snapshotToolCallId,
  snapshotToolName,
  submittedUpdateOperations,
  type A2uiSurfaceRecord,
} from './a2ui-mapping'

const snapshot = (overrides: Partial<ActivitySnapshotEvent> = {}): ActivitySnapshotEvent => ({
  type: EventType.ACTIVITY_SNAPSHOT,
  messageId: 'a2ui-surface-call_1',
  activityType: A2UI_ACTIVITY_TYPE,
  content: {
    toolCallId: 'call_1',
    toolName: 'ask_user',
    a2ui_operations: [{ version: '1.0', createSurface: { surfaceId: 'a2ui-abc' } }],
  },
  replace: true,
  ...overrides,
})

describe('isA2uiSnapshot', () => {
  it('只认 activityType 为 a2ui-surface 的 ACTIVITY_SNAPSHOT', () => {
    expect(isA2uiSnapshot(snapshot())).toBe(true)
    expect(
      isA2uiSnapshot(snapshot({ activityType: 'mcp-apps' })),
      '其它 activityType 不是 A2UI 快照',
    ).toBe(false)
    expect(
      isA2uiSnapshot({ type: EventType.TEXT_MESSAGE_CONTENT } as unknown as BaseEvent),
    ).toBe(false)
  })
})

describe('snapshot 抽取', () => {
  it('toolCallId / toolName / operations / surfaceId 都能取到', () => {
    const s = snapshot()
    expect(snapshotToolCallId(s)).toBe('call_1')
    expect(snapshotToolName(s)).toBe('ask_user')
    expect(snapshotOperations(s)).toHaveLength(1)
    expect(operationsSurfaceId(snapshotOperations(s))).toBe('a2ui-abc')
  })

  it('缺字段或类型不对时安全返回 undefined / 空数组', () => {
    const broken = snapshot({ content: {} })
    expect(snapshotToolCallId(broken)).toBeUndefined()
    expect(snapshotToolName(broken)).toBeUndefined()
    expect(snapshotOperations(broken)).toEqual([])
    expect(operationsSurfaceId([])).toBeUndefined()
    expect(operationsSurfaceId([{ createSurface: {} }])).toBeUndefined()
  })
})

describe('parseA2uiRecords', () => {
  it('解析落库的 JSON 数组字符串', () => {
    const records = parseA2uiRecords(
      JSON.stringify([{ toolCallId: 'call_1', toolName: 'ask_user', surfaceId: 's1', operations: [1] }]),
    )
    expect(records).toEqual([
      { toolCallId: 'call_1', toolName: 'ask_user', surfaceId: 's1', operations: [1] },
    ])
  })

  it('null / 非法 JSON / 结构不对都不抛错，返回空数组', () => {
    expect(parseA2uiRecords(null)).toEqual([])
    expect(parseA2uiRecords('')).toEqual([])
    expect(parseA2uiRecords('不是 JSON')).toEqual([])
    expect(parseA2uiRecords('{"toolCallId":"x"}')).toEqual([])
    expect(parseA2uiRecords(JSON.stringify([{ toolCallId: '', toolName: 'ask_user' }]))).toEqual([])
    expect(parseA2uiRecords(JSON.stringify([{ toolCallId: 'c', toolName: 'present' }]))).toEqual([])
    expect(
      parseA2uiRecords(JSON.stringify([{ toolCallId: 'c', toolName: 'ask_user', surfaceId: 's', operations: 'no' }])),
    ).toEqual([])
  })
})

/** 用户操作消息行的夹具（后端 recordUserAction 写入的形状） */
const actionRow = (partial: Partial<MessageView> & Pick<MessageView, 'a2ui'>): MessageView => ({
  id: 'u1',
  role: 'user',
  content: '已通过界面卡片提交（submit_cloze）：a1=C',
  kind: MESSAGE_KIND_USER_ACTION,
  thinking: null,
  status: null,
  toolCalls: null,
  blocks: null,
  thinkingStartedAt: null,
  thinkingEndedAt: null,
  createdAt: 0,
  ...partial,
})

const userAction = {
  name: 'submit_cloze',
  surfaceId: 'a2ui-s1',
  sourceComponentId: 'submit',
  timestamp: '2026-12-14T06:16:57.909Z',
  context: { a1: ['C'] },
}

describe('parseUserActionRow / collectUserActions', () => {
  it('user_action 行解析出动作对象，其余行返回 undefined', () => {
    expect(parseUserActionRow(actionRow({ a2ui: JSON.stringify(userAction) }))).toEqual(userAction)
    expect(
      parseUserActionRow(actionRow({ a2ui: JSON.stringify(userAction), kind: null })),
    ).toBeUndefined()
    expect(
      parseUserActionRow(actionRow({ a2ui: JSON.stringify(userAction), role: 'assistant' })),
    ).toBeUndefined()
    expect(parseUserActionRow(actionRow({ a2ui: '不是 JSON' }))).toBeUndefined()
    expect(parseUserActionRow(actionRow({ a2ui: JSON.stringify([{ surfaceId: '不是对象' }]) }))).toBeUndefined()
    expect(parseUserActionRow(actionRow({ a2ui: null }))).toBeUndefined()
  })

  it('collectUserActions 按行序收集全部动作', () => {
    const rows = [
      actionRow({ id: 'u1', a2ui: JSON.stringify(userAction) }),
      actionRow({ id: 'u2', a2ui: '不是 JSON' }),
      actionRow({ id: 'u3', a2ui: JSON.stringify({ ...userAction, surfaceId: 'a2ui-s2' }) }),
    ]
    expect(collectUserActions(rows)).toEqual([
      userAction,
      { ...userAction, surfaceId: 'a2ui-s2' },
    ])
  })
})

/** 带提交按钮的画面记录：Button.action.event.context 里 a1/a2 是 @path 绑定，literal 是字面量（模型实际产出的形状） */
const quizRecord: A2uiSurfaceRecord = {
  toolCallId: 'call_quiz',
  toolName: 'render_a2ui',
  surfaceId: 'a2ui-s1',
  operations: [
    {
      version: '1.0',
      createSurface: {
        surfaceId: 'a2ui-s1',
        components: [
          { id: 'root', component: 'Card', child: 'body' },
          {
            id: 'submit',
            component: 'Button',
            label: '提交',
            action: {
              event: {
                name: 'submit_cloze',
                context: { a1: { '@path': '/cloze/a1' }, a2: { '@path': '/cloze/a2' }, literal: { value: 'X' } },
              },
            },
          },
        ],
      },
    },
  ],
}

/** 平铺形状（action.context 直接挂在按钮上）的同一张卡，验证兼容 */
const flatQuizRecord: A2uiSurfaceRecord = {
  ...quizRecord,
  operations: [
    {
      version: '1.0',
      createSurface: {
        surfaceId: 'a2ui-s1',
        components: [
          { id: 'root', component: 'Card', child: 'body' },
          {
            id: 'submit',
            component: 'Button',
            label: '提交',
            action: {
              name: 'submit_cloze',
              context: { a1: { '@path': '/cloze/a1' }, a2: { '@path': '/cloze/a2' } },
            },
          },
        ],
      },
    },
  ],
}

describe('submittedUpdateOperations', () => {
  it('按 @path 绑定把 context 写回数据模型，没有绑定的键跳过（action.event 形状）', () => {
    const action = { ...userAction, context: { a1: ['C'], a2: ['B'], literal: ['C'] } }
    expect(submittedUpdateOperations(quizRecord, action)).toEqual([
      { version: '1.0', updateDataModel: { surfaceId: 'a2ui-s1', path: '/cloze/a1', value: ['C'] } },
      { version: '1.0', updateDataModel: { surfaceId: 'a2ui-s1', path: '/cloze/a2', value: ['B'] } },
    ])
  })

  it('平铺 action.context 形状同样解析', () => {
    const action = { ...userAction, context: { a1: ['C'] } }
    expect(submittedUpdateOperations(flatQuizRecord, action)).toEqual([
      { version: '1.0', updateDataModel: { surfaceId: 'a2ui-s1', path: '/cloze/a1', value: ['C'] } },
    ])
  })

  it('组件不存在 / context 键全是字面量（非 @path 绑定）时返回空数组', () => {
    expect(
      submittedUpdateOperations(quizRecord, { ...userAction, sourceComponentId: 'nope' }),
    ).toEqual([])
    expect(
      submittedUpdateOperations(quizRecord, { ...userAction, context: { literal: ['C'] } }),
    ).toEqual([])
  })
})

describe('interceptA2uiSnapshots', () => {
  it('A2UI 快照被接走（不下发），其余事件原样透传，顺序保持', () => {
    const apply = vi.fn()
    const textEvent = { type: EventType.TEXT_MESSAGE_CONTENT } as unknown as BaseEvent
    const runFinished = { type: EventType.RUN_FINISHED } as unknown as BaseEvent

    const result = of(snapshot(), textEvent, snapshot({ messageId: 'm2' }), runFinished)
      .pipe(interceptA2uiSnapshots(apply), toArray())
      .toPromise()

    return result.then((events) => {
      expect(apply).toHaveBeenCalledTimes(2)
      // assistant-ui 的下游只看到非 A2UI 事件
      expect(events).toEqual([textEvent, runFinished])
    })
  })

  it('错误与完成照常传播', async () => {
    const boom = new Error('boom')
    await new Promise<void>((resolve, reject) => {
      new Observable<BaseEvent>((subscriber) => subscriber.error(boom))
        .pipe(interceptA2uiSnapshots(() => {}))
        .subscribe({
          next: () => reject(new Error('不应下发事件')),
          error: (error) => (error === boom ? resolve() : reject(error)),
          complete: () => reject(new Error('不应完成')),
        })
    })
  })
})
