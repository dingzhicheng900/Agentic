import { HttpAgent } from '@ag-ui/client'

type RunInput = Parameters<HttpAgent['run']>[0]
type WireMessage = RunInput['messages'][number]

/** 本轮新增消息：最后一条 assistant / reasoning 消息之后的部分；一条回复都没有时就是全部 */
export function currentTurn(messages: readonly WireMessage[]): WireMessage[] {
  const lastReply = messages.findLastIndex((m) => m.role === 'assistant' || m.role === 'reasoning')
  return messages.slice(lastReply + 1)
}

/**
 * 只把本轮新增消息发给后端的 HttpAgent。
 * 对话上下文由服务端（AgentScope）记忆，合同是客户端只带本轮新增消息。assistant-ui 运行时固定发整条线程，
 * 后端再截取「最后一条 assistant 之后的部分」，但不把 reasoning 当作一轮的边界：
 * 停止若发生在正文出来之前，那条只有思考的助手消息会让被停止的提问连同思考文本随下一条消息再喂一遍，旧问题也被答掉。
 * 只改发出去的请求体，运行时在客户端维护的消息列表保持完整。
 */
export class TurnOnlyHttpAgent extends HttpAgent {
  protected override requestInit(input: RunInput): RequestInit {
    return super.requestInit({ ...input, messages: currentTurn(input.messages) })
  }
}
