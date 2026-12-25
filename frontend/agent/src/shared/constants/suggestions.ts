/**
 * 首页与会话内空线程共用的示例提示词。
 * 放 shared/constants 而不是 features/home：runtime 的 suggestions（adapters）也要用它，
 * 而 feature 之间不允许互相 import（见仓库根 AGENTS.md「webagent 前端」一节）。
 */
export type Suggestion = {
  /** 点一下就发出去的话 */
  prompt: string
}

export const HOME_SUGGESTIONS: readonly Suggestion[] = [
  { prompt: '帮我梳理一份周报的结构' },
  { prompt: '读一下这个仓库的 README，讲讲怎么跑起来' },
  { prompt: '把这段话翻译成英文并解释用词' },
  { prompt: '写一个正则，匹配中国大陆手机号' },
]
