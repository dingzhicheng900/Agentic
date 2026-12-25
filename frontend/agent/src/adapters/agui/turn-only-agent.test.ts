import { describe, expect, it, vi } from 'vitest'
import { TurnOnlyHttpAgent, currentTurn } from './turn-only-agent'

type WireMessage = Parameters<typeof currentTurn>[0][number]
type RunInput = Parameters<TurnOnlyHttpAgent['run']>[0]

const user = (id: string): WireMessage => ({ id, role: 'user', content: id })
const reasoning = (id: string): WireMessage => ({ id, role: 'reasoning', content: id })
const assistant = (id: string): WireMessage => ({ id, role: 'assistant', content: id })

describe('currentTurn', () => {
  it('一条回复都没有时全部算本轮', () => {
    expect(currentTurn([user('u1')]).map((m) => m.id)).toEqual(['u1'])
  })

  it('正常对话只留最后一条 assistant 之后的消息', () => {
    const thread = [user('u1'), reasoning('a1'), assistant('a1'), user('u2'), reasoning('a2'), assistant('a2'), user('u3')]
    expect(currentTurn(thread).map((m) => m.id)).toEqual(['u3'])
  })

  it('推理阶段被停止（只有思考、没有正文）的那轮不再重发', () => {
    const thread = [assistant('a1'), user('u2'), reasoning('a2'), user('u3')]
    expect(currentTurn(thread).map((m) => m.id)).toEqual(['u3'])
  })
})

describe('TurnOnlyHttpAgent', () => {
  /** 发出去的请求体，以及一段最小的正常结束的 SSE 响应 */
  function runOnce(messages: WireMessage[]) {
    const bodies: RunInput[] = []
    const fetch = vi.fn(async (_url: string, init?: RequestInit) => {
      bodies.push(JSON.parse(String(init?.body)))
      const event = (type: string) => `data: {"type":"${type}","threadId":"t1","runId":"r1"}\n\n`
      return new Response(event('RUN_STARTED') + event('RUN_FINISHED'), {
        headers: { 'Content-Type': 'text/event-stream' },
      })
    })
    const agent = new TurnOnlyHttpAgent({ url: 'http://api.test/api/agui', threadId: 't1', fetch })
    agent.setMessages(messages)
    return agent.runAgent().then(() => ({ agent, bodies }))
  }

  it('请求体只带本轮新增消息，客户端的消息列表保持完整', async () => {
    const thread = [user('u1'), assistant('a1'), user('u2'), reasoning('a2'), user('u3')]
    const { agent, bodies } = await runOnce(thread)

    expect(bodies).toHaveLength(1)
    expect(bodies[0].threadId).toBe('t1')
    expect(bodies[0].messages.map((m) => m.id)).toEqual(['u3'])
    expect(agent.messages.map((m) => m.id)).toEqual(['u1', 'a1', 'u2', 'a2', 'u3'])
  })
})
