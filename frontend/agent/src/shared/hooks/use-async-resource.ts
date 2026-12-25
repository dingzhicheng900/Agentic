import { useCallback, useEffect, useEffectEvent, useState } from 'react'
import { commonCopy } from '@/shared/constants/copy'

export type AsyncResource<T> = {
  /** 最近一次成功的结果；还没成功过时为 null */
  data: T | null
  /** 请求进行中。刷新时 data 仍是上一次的结果，可以照常显示（例如降低不透明度） */
  loading: boolean
  /** 最近一次失败的文案；成功后清空 */
  error: string | null
  /** 入参不变，重新请求一次 */
  reload: () => void
}

/** 一次请求的落定结果：key 是它对应的请求标识，data 可能是更早那次留下的旧数据 */
type Settled<T> = { key: string; data: T | null; error: string | null }

/** 一轮请求的收尾函数：只有这一轮仍是最新时才执行回调 */
export type RequestSettler = (settle: () => void) => void

/**
 * 竞态守卫：每次 start 开一轮，只有最新一轮拿到的 settle 才会执行回调。
 * 例：const guard = createRequestRound(); const first = guard.start(); guard.start(); first(() => setState())  // 不执行，已被第二轮取代
 */
export function createRequestRound() {
  let latest = 0
  return {
    start(): RequestSettler {
      const round = ++latest
      return (settle) => {
        if (round === latest) settle()
      }
    },
    /** 让所有在途的轮次失效（卸载时用） */
    dispose() {
      latest += 1
    },
  }
}

const messageOf = (e: unknown) =>
  e instanceof Error && e.message ? e.message : commonCopy.loadFailed

/**
 * 面板级异步数据。deps 是真正决定这次请求的原始值（字符串 / 数字）：它们变了就重新请求；
 * fetcher 每次渲染都是新函数，不参与比较。
 * 加载态是从「请求是否已落定」推导出来的：首载没有数据（loading 且 data 为 null，出骨架），
 * 刷新时保留上一次的结果；先发后到的旧响应一律丢弃。
 * 例：const trend = useAsyncResource(() => adminApi.trend(range), [range.start, range.end])
 */
export function useAsyncResource<T>(
  fetcher: () => Promise<T>,
  deps: readonly (string | number)[],
): AsyncResource<T> {
  const [settled, setSettled] = useState<Settled<T> | null>(null)
  const [attempt, setAttempt] = useState(0)
  const [guard] = useState(createRequestRound)
  // reload 靠 attempt 让同一入参再请求一次，所以它也进 key
  const key = JSON.stringify([...deps, attempt])

  const run = useEffectEvent((forKey: string) => {
    const settle = guard.start()
    void (async () => {
      try {
        const result = await fetcher()
        settle(() => setSettled({ key: forKey, data: result, error: null }))
      } catch (e) {
        // 失败时保留上一次的数据，调用方可以照常显示旧内容并挂一条错误
        const error = messageOf(e)
        settle(() =>
          setSettled((current) => ({ key: forKey, data: current?.data ?? null, error })),
        )
      }
    })()
  })

  useEffect(() => {
    run(key)
    return () => guard.dispose()
  }, [key, guard])

  const reload = useCallback(() => setAttempt((current) => current + 1), [])
  const current = settled !== null && settled.key === key ? settled : null

  return {
    data: settled?.data ?? null,
    loading: current === null,
    error: current?.error ?? null,
    reload,
  }
}
