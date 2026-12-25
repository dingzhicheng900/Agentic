/**
 * 会话线程的界面文案集中在这里，不散落到组件（修 I3）。
 * 只保留真正被引用的键（评审 P2-6 清掉 14 个零引用键）：
 * 409 冲突文案由后端经 shared/api/http.ts 解析下发，历史加载失败的真串在
 * adapters/runtime/use-session-runtime.ts（adapters 不能反向 import features，故不外移）——
 * 两者都是「后端/适配器文案优先」，不要在这里加看起来生效实则不生效的键。
 */
export const threadCopy = {
  // 过程区两级折叠：外层整段「工作记录」默认收起，展开后是思考/工具两个具体项（也各自默认收起）
  workLog: '工作记录',
  reasoning: '思考过程',
  toolCalls: '工具调用',
  toolCount: (count: number) => `${count} 个工具`,
  toolCallsCount: (count: number) => `${count} 个`,
  argsSummary: (count: number) => `参数 ${count} 项`,
  noArgs: '无参数',
  resultTitle: '返回结果',
  noResult: '没有返回内容',
  unregistered: '未登记',
  workLogHint: '这一轮的思考与工具调用记录，刷新后仍会保留',

  statusConnecting: '正在连接…',
  statusThinking: '正在思考…',
  statusCallingTool: (label: string) => `正在调用 ${label}…`,
  statusGenerating: '正在生成…',
  stoppedMarker: '已停止',

  toolRunning: '进行中',
  toolFailed: '调用失败',
  toolCancelled: '已取消',
  toolWaiting: '等待确认',

  // A2UI 画面（ask_user / render_a2ui）挂载时的三态
  a2uiPreparing: '正在准备界面…',
  a2uiRenderFailed: '界面数据有误，未能显示',
  // A2UI 画面提交后的只读徽标；用户操作消息（界面动作）系统条的类型徽标
  a2uiSubmitted: '已提交',
  userActionLabel: '界面操作',

  // 子任务（agent_spawn）的嵌套过程块；过程只在实时流里，刷新后随消息消失
  subagentRun: '子任务',
  subagentUnnamed: '未命名',
  subagentNoContent: '子任务没有产出内容',

  // 会话刻度尺：导航名、刻度的可访问名称、预览卡里正文为空时的占位
  rulerNavLabel: '对话轮次',
  rulerTurnLabel: (index: number, total: number, input: string) => `第 ${index} 轮，共 ${total} 轮：${input}`,
  rulerNoBody: '这一轮还没有正文',

  errorNotFound: '这个对话不存在或已被删除',
}
