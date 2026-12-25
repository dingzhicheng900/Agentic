import { describe, expect, it, vi } from 'vitest'
import { createRequestRound } from './use-async-resource'

describe('createRequestRound', () => {
  it('只有一轮时正常收尾', () => {
    const guard = createRequestRound()
    const settle = vi.fn()

    guard.start()(settle)

    expect(settle).toHaveBeenCalledTimes(1)
  })

  it('开了新一轮之后，旧一轮的收尾被丢弃', () => {
    const guard = createRequestRound()
    const first = vi.fn()
    const second = vi.fn()

    const settleFirst = guard.start()
    const settleSecond = guard.start()
    settleFirst(first)
    settleSecond(second)

    expect(first).not.toHaveBeenCalled()
    expect(second).toHaveBeenCalledTimes(1)
  })

  it('dispose 之后所有在途的轮次都不再生效', () => {
    const guard = createRequestRound()
    const stale = vi.fn()

    const settle = guard.start()
    guard.dispose()
    settle(stale)

    expect(stale).not.toHaveBeenCalled()
  })

  it('dispose 之后仍可以开新一轮', () => {
    const guard = createRequestRound()
    const fresh = vi.fn()

    guard.dispose()
    guard.start()(fresh)

    expect(fresh).toHaveBeenCalledTimes(1)
  })
})
