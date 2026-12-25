/**
 * 后端 DTO 的 TS 镜像：镜像 agent/webagent/src/main/java/com/dzc/webagent/model/SessionView.java；改后端要同步这里。
 */

/** updatedAt 是毫秒时间戳；列表由后端按它倒序返回 */
export type SessionView = {
  id: string
  title: string
  updatedAt: number
}
