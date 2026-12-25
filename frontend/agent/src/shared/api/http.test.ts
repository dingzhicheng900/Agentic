import { afterEach, describe, expect, it, vi } from 'vitest'

// API_BASE 在模块加载时计算，必须先于 import 设好环境变量
vi.hoisted(() => {
  vi.stubEnv('VITE_API_BASE_URL', 'http://api.test/')
})

import { API_BASE, ApiError, api, apiFetch, onUnauthorized } from '@/shared/api/http'

/** 后端失败信封：code 为错误码、message 可直接展示、data 恒为 null、traceId 供排障 */
const jsonError = (status: number, code: string, message: string) =>
  new Response(JSON.stringify({ code, message, data: null, traceId: 'trace-' + code }), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })

/** 后端成功信封 */
const jsonOk = (data: unknown) =>
  new Response(JSON.stringify({ code: 'OK', message: 'ok', data }), {
    status: 200,
    headers: { 'Content-Type': 'application/json' },
  })

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('apiFetch', () => {
  it('请求带 Cookie（跨域携带登录态）', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonOk(null))
    vi.stubGlobal('fetch', fetchMock)

    await apiFetch('http://api.test/api/actuator/health', { method: 'GET' })

    expect(fetchMock).toHaveBeenCalledWith(
      'http://api.test/api/actuator/health',
      expect.objectContaining({ method: 'GET', credentials: 'include' }),
    )
  })

  it('非 2xx 转成带后端中文文案与错误码的 ApiError', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        jsonError(409, 'SESSION_BUSY', '该会话正在生成回复，请等待完成或点击停止'),
      ),
    )

    const error = await apiFetch('http://api.test/api/agui', { method: 'POST' }).catch((e) => e)

    expect(error).toBeInstanceOf(ApiError)
    expect(error.status).toBe(409)
    expect(error.message).toBe('该会话正在生成回复，请等待完成或点击停止')
    expect(error.code).toBe('SESSION_BUSY')
    expect(error.traceId).toBe('trace-SESSION_BUSY')
  })

  it('错误体不是 JSON 时退回状态码文案，code 是 BAD_RESPONSE', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(new Response('<html>bad gateway</html>', { status: 502 })),
    )

    const error = await apiFetch('http://api.test/api/sessions').catch((e) => e)

    expect(error).toBeInstanceOf(ApiError)
    expect(error.message).toBe('请求失败（HTTP 502）')
    expect(error.code).toBe('BAD_RESPONSE')
    expect(error.traceId).toBeUndefined()
  })

  it('401 通知未登录订阅者，其它状态码不通知', async () => {
    const listener = vi.fn()
    const unsubscribe = onUnauthorized(listener)
    try {
      vi.stubGlobal('fetch', vi.fn().mockResolvedValue(jsonError(401, 'UNAUTHORIZED', '未登录或登录已过期')))
      await apiFetch('http://api.test/api/sessions').catch(() => undefined)
      expect(listener).toHaveBeenCalledTimes(1)

      vi.stubGlobal('fetch', vi.fn().mockResolvedValue(jsonError(404, 'SESSION_NOT_FOUND', '会话不存在')))
      await apiFetch('http://api.test/api/sessions').catch(() => undefined)
      expect(listener).toHaveBeenCalledTimes(1)
    } finally {
      unsubscribe()
    }
  })

  it('网络不通时转成 ApiError(0, NETWORK_ERROR)', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')))

    const error = await apiFetch('http://api.test/api/actuator/health').catch((e) => e)

    expect(error).toBeInstanceOf(ApiError)
    expect(error.status).toBe(0)
    expect(error.code).toBe('NETWORK_ERROR')
    expect(error.message).toBe('无法连接后端，请确认服务已启动')
  })

  it('中断原样抛出：@ag-ui/client 靠它识别用户主动停止', async () => {
    const abortError = new DOMException('The operation was aborted.', 'AbortError')
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(abortError))

    await expect(apiFetch('http://api.test/api/agui')).rejects.toBe(abortError)
  })
})

describe('api', () => {
  it('拼接 API 基址，有请求体时自动设置 JSON 请求头', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonOk({ ok: true }))
    vi.stubGlobal('fetch', fetchMock)

    await expect(api<{ ok: boolean }>('/api/sessions', { method: 'POST', body: '{}' })).resolves.toEqual({
      ok: true,
    })

    expect(API_BASE).toBe('http://api.test')
    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit]
    expect(url).toBe('http://api.test/api/sessions')
    expect(new Headers(init.headers).get('Content-Type')).toBe('application/json')
  })

  it('解包信封并返回 data 本身（不带 code/message 包装）', async () => {
    const data = [{ id: 's1', title: '会话' }]
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(jsonOk(data)))

    // Response.json() 会重新解析 JSON，所以断言深相等：拿到的是 data 数组而非整个信封
    await expect(api<typeof data>('/api/sessions')).resolves.toStrictEqual(data)
  })

  it('无返回体接口解包出 null（api<void>）', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(jsonOk(null)))

    await expect(api<void>('/api/sessions/s1', { method: 'DELETE' })).resolves.toBeNull()
  })

  it('2xx 但信封非法时抛 BAD_RESPONSE 的 ApiError（不走状态码兜底）', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(new Response(JSON.stringify({ ok: true }), { status: 200 })),
    )

    const error = (await api('/api/sessions').catch((e) => e)) as ApiError

    expect(error).toBeInstanceOf(ApiError)
    expect(error.status).toBe(200)
    expect(error.code).toBe('BAD_RESPONSE')
    expect(error.message).toBe('响应格式不对，请稍后重试')
  })
})
