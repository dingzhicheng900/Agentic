/**
 * 会话刻度尺的纯函数部分：轮次模型、预览纯文本、布局数学、当前轮判定、跳转目标与校正循环。
 * 这里不碰 DOM——几何由 TurnRuler 量好传进来，本文件只做算术，所以能在 node 环境下单测。
 */

// —— 几何常量 ——

/** 刻度间距上限：参考图逐像素量的 14px；轮数放不下时收密，下限 2px */
export const RULER_PITCH_MAX = 14
export const RULER_PITCH_MIN = 2
/** 计算刻度间距时预留的上下边距 */
const RULER_EDGE_INSET = 24
/** 刻度右端距滚动条左缘 */
export const RULER_SCROLLBAR_GAP = 8
/** 每条刻度的命中区宽度（刻度最长 20px，右对齐） */
export const RULER_HIT_WIDTH = 24
/** 正文列两侧留白至少这么宽才显示：命中区占掉右缘 32px，其余留给正文 */
export const RULER_MIN_GUTTER = 48
/** 只在鼠标类指针上显示，触屏不做适配 */
export const RULER_POINTER_QUERY = '(hover: hover) and (pointer: fine)'

/** 刻度宽度：普通 / 当前轮 / 被悬浮（或聚焦） */
export const RULER_TICK_NORMAL = 6
export const RULER_TICK_CURRENT = 9
export const RULER_TICK_ACTIVE = 20
/** 离被悬浮刻度 1 格、2 格的邻居宽度；更远的回到普通宽度 */
export const RULER_TICK_NEIGHBOURS: readonly number[] = [14, 9]

/** 预览卡：右缘离刻度列的距离；上下不超出线程区，各留的边 */
export const RULER_CARD_GAP = 8
export const RULER_CARD_EDGE = 8
/**
 * 预览卡的字符上限。行数截断由 line-clamp 负责，这里只是不让超长回复整段进 DOM，
 * 取值远大于 18rem 宽度里 3 行 / 6 行能显示的量，所以永远看不到被它截断。
 */
export const RULER_INPUT_CHARS = 400
export const RULER_BODY_CHARS = 600
/** 可访问名称里原话的截断长度 */
export const RULER_LABEL_INPUT_CHARS = 60

// —— 当前轮与跳转 ——

/** 「已经在视口顶部」「跳转落点没偏」的容差：亚像素与滚动位置取整 */
export const TOP_TOLERANCE_PX = 1
export const JUMP_TOLERANCE_PX = 1
/** 跳转后校正循环：位置连续稳定这么多帧算停；最多盯这么多帧（约 1.5 秒），异常情况下也不一直占着帧 */
export const CORRECTION_STABLE_FRAMES = 8
export const CORRECTION_MAX_FRAMES = 90

export type TurnSource = {
  readonly id: string
  readonly role: string
  readonly content: readonly { readonly type: string; readonly text?: unknown }[]
}

export type TurnHead = { readonly id: string; readonly input: string }

const joinText = (parts: TurnSource['content']): string => {
  let text = ''
  for (const part of parts) {
    // 「正文」只算 text part：思考和工具调用不算
    if (part.type === 'text' && typeof part.text === 'string') text += `${part.text}\n`
  }
  return text
}

/**
 * 每一轮的标识与原话：遇到 user 开新一轮，system 忽略。
 * 不读助手消息的正文——正文只为被悬浮的那一轮取（collectTurnBody），流式生成时刻度列表才不会被带着重算。
 */
export function collectTurnHeads(messages: readonly TurnSource[]): TurnHead[] {
  const heads: TurnHead[] = []
  for (const message of messages) {
    if (message.role !== 'user') continue
    heads.push({ id: message.id, input: plainText(joinText(message.content)) })
  }
  return heads
}

/** 某一轮的助手正文：该轮提问之后、下一条提问之前的 text part；连续几条 assistant 消息并作一段 */
export function collectTurnBody(messages: readonly TurnSource[], turnId: string): string {
  const start = messages.findIndex((message) => message.role === 'user' && message.id === turnId)
  if (start < 0) return ''
  let text = ''
  for (let index = start + 1; index < messages.length; index += 1) {
    const message = messages[index]
    if (message.role === 'user') break
    if (message.role === 'assistant') text += joinText(message.content)
  }
  return plainText(text)
}

const FENCE_LINE = /^(`{3,}|~{3,})/
/** 分隔线 / Setext 标题的下划线 */
const RULE_LINE = /^(?:[-*_]\s*){3,}$|^={3,}$/
/** 表格的分隔行：只有竖线、短横、冒号和空白，且竖线短横都有 */
const TABLE_RULE_LINE = /^\|?[\s|:-]+\|?$/
const HEADING_MARK = /^#{1,6}(?:\s+|$)/
/** ATX 标题的结束符；只对标题行生效，否则行尾的 `C#` 会被削掉 */
const CLOSING_HASHES = /\s+#+$/
const QUOTE_MARK = /^>\s?/
/** 围栏内的行：引用里的围栏每行都带 > 前缀，结束符也一样 */
const QUOTE_PREFIX = /^(?:>\s?)+/
const LIST_MARK = /^(?:[-*+]|\d{1,9}[.)])(?:\s+|$)/
const TASK_MARK = /^\[[ xX]\]\s+/
const INLINE_CODE = /`([^`]+)`/g
/** 行内代码的占位符（私用区字符，正文里不会出现），标记清理做完再放回去 */
const CODE_PLACEHOLDER = /\uE000(\d+)\uE000/g

const isTableRule = (line: string) => line.includes('|') && line.includes('-') && TABLE_RULE_LINE.test(line)
/** 以竖线开头或有两个以上竖线才算表格行；单独一个 `|` 多半是命令管道 */
const isTableRow = (line: string) => line.startsWith('|') || line.split('|').length >= 3

/**
 * markdown → 预览用的纯文本：
 * 去掉代码围栏行（含语言标注）、行首的标题 / 列表 / 引用标记、加粗与删除线符号；链接和图片只留文字；
 * 连续空白折叠成单空格。围栏里的代码内容原样保留。
 * 行内代码先摘出来再清理标记，所以 `**kwargs`、`a | b` 不会被当成加粗或表格。
 * 有意不动的：下划线（`__init__` 这类标识符很常见）、不配对的 `**`（`2**10` 是幂运算）。
 */
export function plainText(markdown: string): string {
  if (!markdown) return ''
  const kept: string[] = []
  let inFence = false
  for (const rawLine of markdown.split(/\r?\n/)) {
    const line = rawLine.trim()
    if (inFence) {
      const bare = line.replace(QUOTE_PREFIX, '')
      if (FENCE_LINE.test(bare)) inFence = false
      else kept.push(bare)
      continue
    }
    const codeSpans: string[] = []
    let text = line.replace(INLINE_CODE, (_match, code: string) => {
      codeSpans.push(code)
      return `\uE000${codeSpans.length - 1}\uE000`
    })
    const isHeading = HEADING_MARK.test(text)
    for (let depth = 0; depth < 3; depth += 1) {
      // 引用、列表里的围栏：剥掉行首标记后再认，剥掉的层数最多 3 层
      const stripped = text
        .replace(HEADING_MARK, '')
        .replace(QUOTE_MARK, '')
        .replace(LIST_MARK, '')
        .replace(TASK_MARK, '')
      if (stripped === text) break
      text = stripped
    }
    // 围栏行只当开关：语言标注不进预览
    if (FENCE_LINE.test(text)) {
      inFence = true
      continue
    }
    if (!text || RULE_LINE.test(text) || isTableRule(text)) continue
    if (isHeading) text = text.replace(CLOSING_HASHES, '')
    if (isTableRow(text)) text = text.replace(/^\|/, '').replace(/\|$/, '').replace(/\s*\|\s*/g, '  ')
    text = text
      // 图片先于链接：嵌在链接文字里的图片先把方括号让出来
      .replace(/!\[([^\]]*)\]\([^)]*\)/g, '$1')
      .replace(/\[([^\]]*)\]\([^)]*\)/g, '$1')
      .replace(/\[([^\]]+)\]\[[^\]]*\]/g, '$1')
      .replace(/\*\*(.+?)\*\*/g, '$1')
      .replace(/~~(.+?)~~/g, '$1')
    kept.push(text.replace(CODE_PLACEHOLDER, (_match, index: string) => codeSpans[Number(index)] ?? ''))
  }
  return kept.join(' ').replace(/\s+/g, ' ').trim()
}

/**
 * 按字符（不是 UTF-16 码元）截断，不切坏 emoji 的代理对。
 * 只对开头多取的一个码元做拆分，长文本（流式中的整段回复）不会整段被拆成字符数组。
 */
export function truncate(text: string, maxChars: number): string {
  if (text.length <= maxChars) return text
  const chars = Array.from(text.slice(0, maxChars + 1)).slice(0, maxChars)
  const last = chars[chars.length - 1]
  // 截断点正好落在代理对中间：末尾剩半个，去掉
  if (last !== undefined && last.length === 1 && /[\uD800-\uDBFF]/.test(last)) chars.pop()
  return chars.join('')
}

// —— 布局数学 ——

const clamp = (value: number, min: number, max: number) => Math.min(Math.max(value, min), max)

/** 四个出现条件全满足才渲染 */
export function isRulerVisible(input: {
  turnCount: number
  scrollable: boolean
  finePointer: boolean
  hasGutter: boolean
}): boolean {
  return input.turnCount >= 2 && input.scrollable && input.finePointer && input.hasGutter
}

/** 正文列两侧留白够不够宽 */
export function hasRulerGutter(clientWidth: number, columnWidth: number): boolean {
  return (clientWidth - columnWidth) / 2 >= RULER_MIN_GUTTER
}

/** 刻度间距：floor(可用高度 ÷ 轮数)，夹在 [2, 14]。轮数超出可用高度时列会从顶部溢出，由浮层裁掉 */
export function rulerPitch(turnCount: number, overlayHeight: number): number {
  if (turnCount <= 0) return RULER_PITCH_MAX
  const available = overlayHeight - 2 * RULER_EDGE_INSET
  return clamp(Math.floor(available / turnCount), RULER_PITCH_MIN, RULER_PITCH_MAX)
}

/**
 * 刻度宽度：被悬浮（或聚焦）的那条 20px，邻居按距离递减到 14 / 9，更远回到普通宽度。
 * 当前轮始终保持不短于自己的 9px——悬浮别处时高亮不缩回普通刻度。
 */
export function tickWidth(index: number, activeIndex: number | null, isCurrent: boolean): number {
  const base = isCurrent ? RULER_TICK_CURRENT : RULER_TICK_NORMAL
  if (activeIndex === null) return base
  const distance = Math.abs(index - activeIndex)
  const falloff = distance === 0 ? RULER_TICK_ACTIVE : (RULER_TICK_NEIGHBOURS[distance - 1] ?? 0)
  return Math.max(base, falloff)
}

/** 整列垂直居中。放不下时保留最新轮次，较早的刻度从顶部溢出。 */
export function rulerTop(turnCount: number, pitch: number, overlayHeight: number): number {
  const freeHeight = overlayHeight - turnCount * pitch
  return Math.min(freeHeight / 2, freeHeight - RULER_EDGE_INSET)
}

/** 刻度中心相对浮层顶部的 y，预览卡用它与刻度对齐。 */
export function tickCenterY(index: number, turnCount: number, pitch: number, overlayHeight: number): number {
  return rulerTop(turnCount, pitch, overlayHeight) + (index + 0.5) * pitch
}

/** 预览卡顶部：垂直居中于刻度，上下不超出线程区（各留 8px），贴边时内移 */
export function cardTop(centerY: number, cardHeight: number, overlayHeight: number): number {
  const lowest = overlayHeight - RULER_CARD_EDGE - cardHeight
  return clamp(centerY - cardHeight / 2, RULER_CARD_EDGE, Math.max(RULER_CARD_EDGE, lowest))
}

/**
 * 当前轮。offsets 是各轮用户消息顶部相对视口顶部的偏移（在视口上方为负）：
 * 1. 通常：顶部已经在视口顶部或其上方的最后一轮；一条都没到顶（滚到最上面）时指第一轮
 * 2. 已滚到底：最后一轮
 * 3. 刚跳转完：被跳到的那一轮（heldId），直到用户再次自己滚动
 */
export function pickCurrentTurn(
  ids: readonly string[],
  offsets: readonly number[],
  options: { isAtBottom: boolean; heldId: string | null },
): string | null {
  const last = ids.length - 1
  if (last < 0) return null
  if (options.heldId !== null && ids.includes(options.heldId)) return options.heldId
  if (options.isAtBottom) return ids[last]
  for (let index = last; index >= 0; index -= 1) {
    if (offsets[index]! <= TOP_TOLERANCE_PX) return ids[index]!
  }
  return ids[0]!
}

/** 跳转目标：把该轮用户消息的顶部对到视口顶部，等于在当前滚动位置上加它此刻距视口顶部的偏移 */
export function jumpScrollTop(scrollTop: number, anchorOffsetTop: number): number {
  return Math.max(0, scrollTop + anchorOffsetTop)
}

// —— 跳转后的校正循环 ——

export type CorrectionReason = 'stable' | 'capped' | 'interrupted' | 'lost'

export type JumpCorrectionPort = {
  /** 目标此刻的状态；目标节点已经不在了返回 null */
  measure: () => { delta: number; scrollTop: number; canCorrect: boolean } | null
  scrollTo: (top: number) => void
  requestFrame: (callback: () => void) => number
  cancelFrame: (handle: number) => void
  onSettle: (reason: CorrectionReason) => void
}

export type JumpCorrection = {
  start: () => void
  /** 静默停止，不回调 */
  stop: () => void
  isActive: () => boolean
}

/**
 * 跳转后盯住目标若干帧：屏幕外的消息是占位高度，跳过去之后才真正渲染，
 * 上方内容一变高，目标就被顶走。每帧量一次，偏移超过 1px 就即时修正，位置连续稳定若干帧后停。
 *
 * 停止的原因：
 * - stable  位置稳定了；capped  盯到帧数上限。这两种都保持跳转后的高亮。
 * - interrupted  滚动位置变了而目标没被布局顶走——是别人在滚（用户、库的自动滚动）。
 * - lost  目标节点不在了。
 * 用户一旦自己滚动（滚轮、触摸、按键、拖滚动条）由调用方直接 stop()。
 */
export function createJumpCorrection(port: JumpCorrectionPort): JumpCorrection {
  let frame: number | null = null
  /** 上一帧结束时（或上一次修正后）的滚动位置，用来分辨「别人在滚」和「布局把目标顶走」 */
  let expectedTop: number | null = null
  let frames = 0
  let stable = 0

  const settle = (reason: CorrectionReason) => {
    if (frame !== null) {
      port.cancelFrame(frame)
      frame = null
    }
    port.onSettle(reason)
  }

  const tick = () => {
    frame = null
    const snapshot = port.measure()
    if (!snapshot) {
      settle('lost')
      return
    }
    const { delta, scrollTop, canCorrect } = snapshot
    const moved = expectedTop === null ? 0 : scrollTop - expectedTop
    // 布局位移只动目标、不动滚动位置（或滚动位置与目标同向变化）；外部滚动则滚动位置变了多少、目标就反向偏多少
    if (Math.abs(moved) > JUMP_TOLERANCE_PX && Math.abs(moved + delta) <= JUMP_TOLERANCE_PX) {
      settle('interrupted')
      return
    }
    frames += 1
    if (Math.abs(delta) > JUMP_TOLERANCE_PX && canCorrect) {
      port.scrollTo(scrollTop + delta)
      stable = 0
      // 读回实际值：目标离滚动边界太近时会被浏览器夹住，修正不一定到位
      expectedTop = port.measure()?.scrollTop ?? scrollTop + delta
    } else {
      stable += 1
      expectedTop = scrollTop
    }
    if (stable >= CORRECTION_STABLE_FRAMES) {
      settle('stable')
      return
    }
    if (frames >= CORRECTION_MAX_FRAMES) {
      settle('capped')
      return
    }
    frame = port.requestFrame(tick)
  }

  return {
    start: () => {
      if (frame !== null) port.cancelFrame(frame)
      expectedTop = null
      frames = 0
      stable = 0
      frame = port.requestFrame(tick)
    },
    stop: () => {
      if (frame === null) return
      port.cancelFrame(frame)
      frame = null
    },
    isActive: () => frame !== null,
  }
}
