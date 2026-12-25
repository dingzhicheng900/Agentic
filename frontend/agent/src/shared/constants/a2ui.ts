/**
 * A2UI 画面工具名常量。后端工具（ChatService / A2uiRunEvents）与前端适配层、挂载层共用，
 * 所以放 shared/constants 而不是 features（回放与挂载分属 adapters 与 features 两层）。
 */

/** ask_user：向用户提问的固定版式卡片（选项按钮或输入框） */
export const ASK_USER_TOOL = 'ask_user'

/** render_a2ui：模型按官方基础目录自绘画面 */
export const RENDER_A2UI_TOOL = 'render_a2ui'

/** 注册为「独立展示」界面的 A2UI 后端工具名单 */
export const A2UI_TOOLS = [ASK_USER_TOOL, RENDER_A2UI_TOOL] as const

export type A2uiToolName = (typeof A2UI_TOOLS)[number]
