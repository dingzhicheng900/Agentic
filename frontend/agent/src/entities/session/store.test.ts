import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('./api', () => ({
  sessionsApi: {
    list: vi.fn(),
    create: vi.fn(),
    rename: vi.fn(),
    remove: vi.fn(),
  },
}))

import { sessionsApi } from './api'
import { ApiError } from '@/shared/api/http'
import { EMPTY_SESSION_TITLE, useSessionStore } from './store'
import type { SessionView } from './types'

const list = vi.mocked(sessionsApi.list)
const createSession = vi.mocked(sessionsApi.create)
const rename = vi.mocked(sessionsApi.rename)
const remove = vi.mocked(sessionsApi.remove)

const session = (id: string, title = '会话'): SessionView => ({ id, title, updatedAt: 0 })

/** 手动控制的 promise：用来验证「并发合并」这种时序行为 */
function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

beforeEach(() => {
  vi.clearAllMocks()
  useSessionStore.getState().reset()
})

describe('会话列表 store · refresh', () => {
  it('写入列表并结束加载态', async () => {
    list.mockResolvedValue([session('s1')])

    await useSessionStore.getState().refresh()

    const state = useSessionStore.getState()
    expect(state.sessions).toEqual([session('s1')])
    expect(state.loading).toBe(false)
    expect(state.error).toBeNull()
  })

  it('并发调用合并成一次请求，并返回同一个 promise', async () => {
    const pending = deferred<SessionView[]>()
    list.mockReturnValue(pending.promise)

    const first = useSessionStore.getState().refresh()
    const second = useSessionStore.getState().refresh()

    expect(second).toBe(first)
    pending.resolve([session('s1')])
    await first
    expect(list).toHaveBeenCalledTimes(1)
  })

  it('ApiError 直接用后端中文文案', async () => {
    list.mockRejectedValue(new ApiError(409, '该会话正在生成回复，请等待完成或点击停止'))

    await useSessionStore.getState().refresh()

    expect(useSessionStore.getState().error).toBe('该会话正在生成回复，请等待完成或点击停止')
    expect(useSessionStore.getState().loading).toBe(false)
  })

  it('非 ApiError 退回通用文案', async () => {
    list.mockRejectedValue(new TypeError('boom'))

    await useSessionStore.getState().refresh()

    expect(useSessionStore.getState().error).toBe('会话列表加载失败')
  })

  it('reset 之后才回来的响应不再写状态（等价于旧 SessionsProvider 卸载）', async () => {
    const pending = deferred<SessionView[]>()
    list.mockReturnValue(pending.promise)
    const inFlight = useSessionStore.getState().refresh()

    useSessionStore.getState().reset()
    pending.resolve([session('stale')])
    await inFlight

    expect(useSessionStore.getState().sessions).toEqual([])
    expect(useSessionStore.getState().loading).toBe(true)
  })
})

describe('会话列表 store · create', () => {
  it('已有空会话时直接复用，不再发新建请求', async () => {
    list.mockResolvedValue([session('s1', EMPTY_SESSION_TITLE)])
    await useSessionStore.getState().refresh()

    const created = await useSessionStore.getState().create()

    expect(created).toEqual(session('s1', EMPTY_SESSION_TITLE))
    expect(createSession).not.toHaveBeenCalled()
  })

  it('连点「新建」只建一个会话（并发合并）', async () => {
    const pending = deferred<SessionView>()
    createSession.mockReturnValue(pending.promise)
    list.mockResolvedValue([])

    const first = useSessionStore.getState().create()
    const second = useSessionStore.getState().create()

    expect(second).toBe(first)
    pending.resolve(session('s9', EMPTY_SESSION_TITLE))
    await first
    expect(createSession).toHaveBeenCalledTimes(1)
  })

  it('建完刷新列表', async () => {
    list.mockResolvedValue([])
    await useSessionStore.getState().refresh()
    createSession.mockResolvedValue(session('s9', EMPTY_SESSION_TITLE))
    list.mockResolvedValue([session('s9', EMPTY_SESSION_TITLE)])

    await useSessionStore.getState().create()

    // 一次首载 + 一次链式刷新
    expect(list).toHaveBeenCalledTimes(2)
    expect(useSessionStore.getState().sessions).toEqual([session('s9', EMPTY_SESSION_TITLE)])
  })

  it('失败原样抛出，交给调用方展示中文文案', async () => {
    list.mockResolvedValue([])
    createSession.mockRejectedValue(new ApiError(500, '服务器开小差了'))

    await expect(useSessionStore.getState().create()).rejects.toThrow('服务器开小差了')
  })
})

describe('会话列表 store · rename / remove', () => {
  it('改名与删除成功后都刷新列表', async () => {
    rename.mockResolvedValue(undefined)
    remove.mockResolvedValue(undefined)
    list.mockResolvedValue([])

    await useSessionStore.getState().rename('s1', '新名字')
    await useSessionStore.getState().remove('s1')

    expect(rename).toHaveBeenCalledWith('s1', '新名字')
    expect(remove).toHaveBeenCalledWith('s1')
    expect(list).toHaveBeenCalledTimes(2)
  })

  it('接口失败原样抛出，不刷新列表', async () => {
    remove.mockRejectedValue(new ApiError(404, '会话不存在'))

    await expect(useSessionStore.getState().remove('s1')).rejects.toThrow('会话不存在')
    expect(list).not.toHaveBeenCalled()
  })
})

describe('会话列表 store · reset 之后链式 refresh 不写状态（评审 P1-1）', () => {
  it('create 在飞时 reset：链式 refresh 回来不写列表，create 仍返回新建对象', async () => {
    list.mockResolvedValueOnce([])
    const chained = deferred<SessionView[]>()
    list.mockReturnValueOnce(chained.promise)
    createSession.mockResolvedValue(session('s9'))

    const createdPromise = useSessionStore.getState().create()
    // 等链式 refresh 真正发出（第一次 list 是 create 入口等首载，第二次才是链式）
    await vi.waitFor(() => expect(list).toHaveBeenCalledTimes(2))

    useSessionStore.getState().reset()
    chained.resolve([session('stale')])
    const created = await createdPromise

    expect(created).toEqual(session('s9'))
    expect(useSessionStore.getState().sessions).toEqual([])
    expect(useSessionStore.getState().loading).toBe(true)
    expect(useSessionStore.getState().error).toBeNull()
  })

  it('rename 在飞时 reset：链式 refresh 回来不写列表', async () => {
    rename.mockResolvedValue(undefined)
    const chained = deferred<SessionView[]>()
    list.mockReturnValue(chained.promise)

    const renamePromise = useSessionStore.getState().rename('s1', '新名字')
    await vi.waitFor(() => expect(list).toHaveBeenCalledTimes(1))

    useSessionStore.getState().reset()
    chained.resolve([session('stale')])
    await renamePromise

    expect(useSessionStore.getState().sessions).toEqual([])
    expect(useSessionStore.getState().loading).toBe(true)
  })

  it('remove 在飞时 reset：链式 refresh 回来不写列表、也不写上一代 error', async () => {
    remove.mockResolvedValue(undefined)
    const chained = deferred<SessionView[]>()
    list.mockReturnValue(chained.promise)

    const removePromise = useSessionStore.getState().remove('s1')
    await vi.waitFor(() => expect(list).toHaveBeenCalledTimes(1))

    useSessionStore.getState().reset()
    chained.reject(new ApiError(500, '上一代的错误'))
    await removePromise

    expect(useSessionStore.getState().sessions).toEqual([])
    expect(useSessionStore.getState().error).toBeNull()
    expect(useSessionStore.getState().loading).toBe(true)
  })
})

describe('会话列表 store · 首载竞态下的空会话复用（评审 P1-2）', () => {
  it('loading 未落定时调 create：先等列表，发现空会话则复用、不发 POST', async () => {
    const pendingList = deferred<SessionView[]>()
    list.mockReturnValue(pendingList.promise)

    const createdPromise = useSessionStore.getState().create()
    expect(createSession).not.toHaveBeenCalled()

    pendingList.resolve([session('s1', EMPTY_SESSION_TITLE)])
    const created = await createdPromise

    expect(created).toEqual(session('s1', EMPTY_SESSION_TITLE))
    expect(createSession).not.toHaveBeenCalled()
    expect(list).toHaveBeenCalledTimes(1)
  })
})
