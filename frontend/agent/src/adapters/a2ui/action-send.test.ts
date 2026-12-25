import { describe, expect, it } from 'vitest'
import type { CreateAppendMessage } from '@assistant-ui/react'
import { MESSAGE_KIND_USER_ACTION } from '@/entities/message'
import { createA2uiActionSender, summarizeA2uiAction, type A2uiActionThreadBinding } from './action-send'

const action = {
  name: 'submit_cloze',
  surfaceId: 'a2ui-s1',
  sourceComponentId: 'submit',
  timestamp: '2026-12-14T06:16:57.909Z',
  context: { a1: ['C'], a2: ['B', 'A'] },
}

/** thread 绑定的测试替身：记录 append 调用，isRunning 可切换（切换时触发订阅者） */
function fakeThread(initialRunning = false) {
  const appends: Exclude<CreateAppendMessage, string>[] = []
  const listeners = new Set<() => void>()
  let running = initialRunning
  const binding: A2uiActionThreadBinding = {
    append(message) {
      appends.push(message)
    },
    getState: () => ({ isRunning: running }),
    subscribe(listener) {
      listeners.add(listener)
      return () => listeners.delete(listener)
    },
  }
  return {
    binding,
    appends,
    listenerCount: () => listeners.size,
    setRunning(value: boolean) {
      running = value
      listeners.forEach((listener) => listener())
    },
  }
}

describe('summarizeA2uiAction', () => {
  it('默认格式：动作名 + context 键值（数组用「、」连接）', () => {
    expect(summarizeA2uiAction(action)).toBe('已通过界面卡片提交（submit_cloze）：a1=C、a2=B、A')
  })

  it('动作自带 userMessage 时直接使用', () => {
    expect(summarizeA2uiAction({ ...action, userMessage: '  我选好了  ' })).toBe('我选好了')
  })

  it('非原始值序列化成 JSON，超长截断', () => {
    expect(summarizeA2uiAction({ ...action, context: { nested: { a: 1 } } })).toBe(
      '已通过界面卡片提交（submit_cloze）：nested={"a":1}',
    )
    const long = 'x'.repeat(300)
    const text = summarizeA2uiAction({ ...action, context: { k: long } })
    expect(text).toHaveLength(201)
    expect(text.endsWith('…')).toBe(true)
  })
})

describe('createA2uiActionSender', () => {
  it('空闲时立即 append：用户操作消息 + 动作经 runConfig.custom 透传', () => {
    const thread = fakeThread(false)
    const send = createA2uiActionSender(thread.binding)
    send(action)

    expect(thread.appends).toHaveLength(1)
    const message = thread.appends[0]
    expect(message.role).toBe('user')
    expect(message.content).toEqual([{ type: 'text', text: summarizeA2uiAction(action) }])
    expect(message.metadata).toEqual({ custom: { kind: MESSAGE_KIND_USER_ACTION } })
    expect(message.runConfig).toEqual({ custom: { a2uiAction: { userAction: action } } })
    // 发送完不再挂着订阅
    expect(thread.listenerCount()).toBe(0)
  })

  it('生成中先排队、空闲沿上再发（flush 后退订）', () => {
    const thread = fakeThread(true)
    const send = createA2uiActionSender(thread.binding)
    send(action)

    expect(thread.appends).toHaveLength(0)
    expect(thread.listenerCount()).toBe(1)

    thread.setRunning(false)
    expect(thread.appends).toHaveLength(1)
    expect(thread.listenerCount()).toBe(0)
  })

  it('同一时刻只保留一个排队动作（画面已锁定，防御）', () => {
    const thread = fakeThread(true)
    const send = createA2uiActionSender(thread.binding)
    const second = { ...action, surfaceId: 'a2ui-s2' }
    send(action)
    send(second)

    thread.setRunning(false)
    expect(thread.appends).toHaveLength(1)
    expect(thread.appends[0]?.runConfig).toEqual({ custom: { a2uiAction: { userAction: action } } })
  })

  it('状态通知到达但仍在运行时继续等（不误发）', () => {
    const thread = fakeThread(true)
    const send = createA2uiActionSender(thread.binding)
    send(action)
    // 一次无关的状态通知（仍 running）不触发发送，订阅保持
    thread.setRunning(true)
    expect(thread.appends).toHaveLength(0)
    expect(thread.listenerCount()).toBe(1)
  })
})
