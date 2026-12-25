import {
  memo,
  useCallback,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
  type FocusEvent as ReactFocusEvent,
  type KeyboardEvent as ReactKeyboardEvent,
  type RefObject,
} from 'react'
import { useAuiState, useThreadViewportStore, type AssistantState } from '@assistant-ui/react'
import { useMediaQuery } from '@/shared/hooks/use-media-query'
import { cn } from '@/lib/utils'
import { threadCopy } from '../copy'
import { TurnRulerPreview } from './TurnRulerPreview'
import {
  JUMP_TOLERANCE_PX,
  RULER_CARD_GAP,
  RULER_HIT_WIDTH,
  RULER_LABEL_INPUT_CHARS,
  RULER_POINTER_QUERY,
  RULER_SCROLLBAR_GAP,
  collectTurnHeads,
  createJumpCorrection,
  hasRulerGutter,
  isRulerVisible,
  jumpScrollTop,
  pickCurrentTurn,
  rulerPitch,
  rulerTop,
  tickCenterY,
  tickWidth,
  truncate,
  type JumpCorrection,
  type TurnHead,
} from './turn-ruler-model'

/** 滚动容器：registry thread.aui.tsx 的 ThreadRoot 写在 Viewport 上的 data-slot（契约由 turn-ruler-contract.test.ts 盯着） */
const VIEWPORT_SELECTOR = '[data-slot="aui_thread-viewport"]'
/** 每轮的锚点节点：assistant-ui 的 MessagePrimitive.Root 输出，库自己的自动滚动也靠它找消息 */
const MESSAGE_SELECTOR = '[data-message-id]'
const TEXT_ENTRY_SELECTOR = 'textarea, input, select, [contenteditable]:not([contenteditable="false"])'
/** 会让视口自己滚动的按键 */
const SCROLL_KEYS = new Set([' ', 'ArrowUp', 'ArrowDown', 'PageUp', 'PageDown', 'Home', 'End'])
/** 刻度间的焦点移动；回车 / 空格走按钮原生的 click，不用单独处理 */
const KEY_MOVES: Record<string, (index: number, last: number) => number> = {
  ArrowDown: (index, last) => Math.min(index + 1, last),
  ArrowRight: (index, last) => Math.min(index + 1, last),
  ArrowUp: (index) => Math.max(index - 1, 0),
  ArrowLeft: (index) => Math.max(index - 1, 0),
  Home: () => 0,
  End: (_index, last) => last,
}

// 各用户消息的 id 与原话拼成一个字符串键：只在轮次增减时重渲染，流式生成不触发
const selectTurnHeads = (state: AssistantState) => JSON.stringify(collectTurnHeads(state.thread.messages))

/**
 * 量出来的浮层几何。只存派生值：流式生成时 scrollHeight 每帧都在变，存原值会带着整个刻度尺重渲染。
 * viewport 的矩形相对 SessionThread 的 wrapper 计算，不假设两者重合。
 */
type RulerGeometry = {
  top: number
  left: number
  width: number
  height: number
  scrollbarWidth: number
  scrollable: boolean
  hasGutter: boolean
}

/** 某轮用户消息顶部距视口顶部的偏移（在视口上方为负）；节点不在了给 null */
function anchorOffset(viewport: HTMLElement, turnId: string): number | null {
  const anchor = viewport.querySelector<HTMLElement>(`[data-message-id="${CSS.escape(turnId)}"]`)
  return anchor ? anchor.getBoundingClientRect().top - viewport.getBoundingClientRect().top : null
}

function measureGeometry(viewport: HTMLElement, wrapper: HTMLElement): RulerGeometry {
  const wrapperRect = wrapper.getBoundingClientRect()
  const rect = viewport.getBoundingClientRect()
  // 正文列 = viewport 的第一个子元素（registry 里 mx-auto max-w-(--thread-max-width) 那个 div）
  const columnWidth = viewport.firstElementChild?.getBoundingClientRect().width ?? viewport.clientWidth
  return {
    top: rect.top - wrapperRect.top,
    left: rect.left - wrapperRect.left,
    width: rect.width,
    height: rect.height,
    scrollbarWidth: Math.max(0, viewport.offsetWidth - viewport.clientWidth),
    scrollable: viewport.scrollHeight > viewport.clientHeight,
    hasGutter: hasRulerGutter(viewport.clientWidth, columnWidth),
  }
}

const nearly = (a: number, b: number) => Math.abs(a - b) < 0.5
const sameGeometry = (a: RulerGeometry | null, b: RulerGeometry): boolean =>
  a !== null &&
  nearly(a.top, b.top) &&
  nearly(a.left, b.left) &&
  nearly(a.width, b.width) &&
  nearly(a.height, b.height) &&
  nearly(a.scrollbarWidth, b.scrollbarWidth) &&
  a.scrollable === b.scrollable &&
  a.hasGutter === b.hasGutter

function measureCurrentTurn(
  viewport: HTMLElement,
  heads: readonly TurnHead[],
  isAtBottom: boolean,
  heldId: string | null,
): string | null {
  if (heads.length === 0) return null
  const viewportTop = viewport.getBoundingClientRect().top
  // 一次遍历建索引：轮数多时比每轮各查一次便宜
  const anchors = new Map<string, HTMLElement>()
  for (const element of viewport.querySelectorAll<HTMLElement>(MESSAGE_SELECTOR)) {
    const id = element.dataset.messageId
    if (id && !anchors.has(id)) anchors.set(id, element)
  }
  const offsets = heads.map((head) => {
    const anchor = anchors.get(head.id)
    return anchor ? anchor.getBoundingClientRect().top - viewportTop : Number.POSITIVE_INFINITY
  })
  return pickCurrentTurn(
    heads.map((head) => head.id),
    offsets,
    { isAtBottom, heldId },
  )
}

type RulerTickProps = {
  id: string
  label: string
  width: number
  tone: 'normal' | 'current' | 'active'
  current: boolean
  pitch: number
  tabIndex: 0 | -1
  onHover: (turnId: string) => void
  onFocus: (turnId: string, event: ReactFocusEvent<HTMLButtonElement>) => void
  onBlur: (turnId: string) => void
  onJump: (turnId: string) => void
}

const TICK_TONE_CLASS = {
  normal: 'bg-rail',
  current: 'bg-muted-foreground',
  active: 'bg-foreground',
} as const

/**
 * 一条刻度：命中区是整条槽（宽 24px、高 = 间距），横线右对齐在里面。
 * memo 隔开：悬浮 / 当前轮变化只重渲染宽度或颜色真的变了的那几条，其余刻度不动。
 */
const RulerTick = memo(function RulerTick({
  id,
  label,
  width,
  tone,
  current,
  pitch,
  tabIndex,
  onHover,
  onFocus,
  onBlur,
  onJump,
}: RulerTickProps) {
  return (
    <button
      type="button"
      data-slot="turn-ruler-tick"
      data-turn-id={id}
      aria-label={label}
      aria-current={current ? 'true' : undefined}
      tabIndex={tabIndex}
      onPointerEnter={() => onHover(id)}
      onFocus={(event) => onFocus(id, event)}
      onBlur={() => onBlur(id)}
      onClick={() => onJump(id)}
      className="group pointer-events-auto flex items-center justify-end outline-none"
      style={{ height: pitch }}
    >
      <span
        aria-hidden
        className={cn(
          'block h-0.5 rounded-full transition-[width] duration-(--motion-fast) ease-(--ease-out) motion-reduce:transition-none',
          // 聚焦环画在横线自己身上（一圈纸色垫底 + 赭石环），而不是整个命中区
          'group-focus-visible:ring-2 group-focus-visible:ring-ring group-focus-visible:ring-offset-2 group-focus-visible:ring-offset-background',
          TICK_TONE_CLASS[tone],
        )}
        style={{ width }}
      />
    </button>
  )
})

/**
 * 会话刻度尺：多轮会话在线程右缘给出一轮一条的刻度，悬浮出预览卡，点击跳到该轮。
 * 它是 <Thread> 旁边的兄弟浮层，靠 registry / assistant-ui 已有的 DOM 标记找滚动容器和每轮的锚点节点，
 * 零 registry 改动；出现条件见 isRulerVisible，不满足时不渲染任何 DOM。
 *
 * 当前轮、几何这些量出来的值只在回调里更新（滚动、ResizeObserver、点击），React 状态里没有「在 effect 里 setState」；
 * 流式生成时 heads 键不变、几何的派生值不变，整个刻度尺不重渲染，只有被悬浮的预览卡跟着正文变。
 */
export function TurnRuler({ containerRef }: { containerRef: RefObject<HTMLElement | null> }) {
  const headsJson = useAuiState(selectTurnHeads)
  const heads = useMemo(() => JSON.parse(headsJson) as TurnHead[], [headsJson])
  const finePointer = useMediaQuery(RULER_POINTER_QUERY)
  // <Thread> 外面只有 isAtBottom 有意义：内层 viewport store 把它镜像到外层，和「回到底部」按钮的显隐是同一个判定。
  // 不订阅、用的时候现读：既拿到的总是最新值，刻度尺也不会因为它翻来翻去而重渲染
  const viewportStore = useThreadViewportStore({ optional: true })

  const [geometry, setGeometry] = useState<RulerGeometry | null>(null)
  const [currentId, setCurrentId] = useState<string | null>(null)
  const [hoveredId, setHoveredId] = useState<string | null>(null)
  const [focusedId, setFocusedId] = useState<string | null>(null)

  const navRef = useRef<HTMLElement>(null)
  const viewportRef = useRef<HTMLElement | null>(null)
  // 事件回调里要读的最新轮次
  const latestHeads = useRef(heads)
  // 刚跳转到的那一轮：保持高亮直到用户再次自己滚动。它只影响当前轮的算法，不用进 React 状态
  const heldRef = useRef<string | null>(null)
  const correctionRef = useRef<JumpCorrection | null>(null)
  const correctionTarget = useRef<string | null>(null)

  /** 按此刻的 DOM 重算当前轮。滚动（rAF 合并）、内容尺寸变化、轮次增减、跳转之后都走这里 */
  const syncCurrentTurn = useCallback(() => {
    const viewport = viewportRef.current
    // 校正循环期间，滚动事件来自它自己的修正；当前轮与保持都归循环管
    if (!viewport || correctionRef.current?.isActive()) return
    let held = heldRef.current
    if (held !== null) {
      const offset = anchorOffset(viewport, held)
      // 被跳到的那一轮离开了视口顶部 = 用户（或库）自己滚走了，解除保持
      if (offset === null || Math.abs(offset) > JUMP_TOLERANCE_PX) held = null
    }
    heldRef.current = held
    const next = measureCurrentTurn(viewport, latestHeads.current, viewportStore?.getState().isAtBottom ?? true, held)
    setCurrentId((prev) => (prev === next ? prev : next))
  }, [viewportStore])

  useLayoutEffect(() => {
    latestHeads.current = heads
    // 轮次增减后当前轮可能跟着变（内容高度不一定变，ResizeObserver 未必会响），下一帧补算一次
    const handle = requestAnimationFrame(syncCurrentTurn)
    return () => cancelAnimationFrame(handle)
  }, [heads, syncCurrentTurn])

  // 外框是父节点，首次提交时它的 ref 可能晚于子组件的 layout effect 才赋值。
  useEffect(() => {
    const wrapper = containerRef.current
    const viewport = wrapper?.querySelector<HTMLElement>(VIEWPORT_SELECTOR) ?? null
    // 找不到滚动容器（比如重新拉 registry 后 data-slot 改了名）就什么都不做：刻度尺不出现，也不报错
    if (!wrapper || !viewport) return
    viewportRef.current = viewport
    const column = viewport.firstElementChild

    // viewport 与正文列各挂一个 ResizeObserver：重算「是否可滚动」「留白够不够」，内容长高后当前轮也可能跨过一轮
    const observer = new ResizeObserver(() => {
      const next = measureGeometry(viewport, wrapper)
      setGeometry((prev) => (sameGeometry(prev, next) ? prev : next))
      syncCurrentTurn()
    })
    observer.observe(viewport)
    if (column) observer.observe(column)

    // 滚动监听 passive，用 requestAnimationFrame 合并
    let pending = 0
    const schedule = () => {
      if (pending) return
      pending = requestAnimationFrame(() => {
        pending = 0
        syncCurrentTurn()
      })
    }
    viewport.addEventListener('scroll', schedule, { passive: true })

    // 用户一旦自己滚动（滚轮、触摸、滚动键、拖滚动条）就不再校正，不和用户抢滚动位置
    const stopCorrection = () => correctionRef.current?.stop()
    const onPointerDown = (event: PointerEvent) => {
      // 直接落在 viewport 上的按下 = 滚动条或留白处；落在消息上的按下是点击 / 选字，不算滚动
      if (event.target === viewport) stopCorrection()
    }
    const onKeyDown = (event: KeyboardEvent) => {
      const target = event.target
      if (!SCROLL_KEYS.has(event.key)) return
      // 输入框里的方向键、空格是在编辑，不会滚动视口
      if (target instanceof Element && target.closest(TEXT_ENTRY_SELECTOR)) return
      stopCorrection()
    }
    viewport.addEventListener('wheel', stopCorrection, { passive: true })
    viewport.addEventListener('touchmove', stopCorrection, { passive: true })
    viewport.addEventListener('pointerdown', onPointerDown)
    viewport.addEventListener('keydown', onKeyDown)

    // 跳转后的校正循环：这里只负责量偏移和滚动，决策在 turn-ruler-model 的 createJumpCorrection
    const correction = createJumpCorrection({
      measure: () => {
        const turnId = correctionTarget.current
        const delta = turnId === null ? null : anchorOffset(viewport, turnId)
        if (delta === null) return null
        // 离滚动边界太近时修不动（会被浏览器夹住），不算未稳定
        const room = delta > 0 ? viewport.scrollHeight - viewport.clientHeight - viewport.scrollTop : viewport.scrollTop
        return { delta, scrollTop: viewport.scrollTop, canCorrect: room > JUMP_TOLERANCE_PX }
      },
      scrollTo: (top) => viewport.scrollTo({ top, behavior: 'instant' }),
      requestFrame: (callback) => requestAnimationFrame(callback),
      cancelFrame: (handle) => cancelAnimationFrame(handle),
      onSettle: (reason) => {
        // 被外部滚动打断：那一帧的滚动事件已经被循环挡掉，这里按新位置补算一次
        if (reason === 'interrupted') syncCurrentTurn()
      },
    })
    correctionRef.current = correction

    return () => {
      cancelAnimationFrame(pending)
      correction.stop()
      observer.disconnect()
      viewport.removeEventListener('scroll', schedule)
      viewport.removeEventListener('wheel', stopCorrection)
      viewport.removeEventListener('touchmove', stopCorrection)
      viewport.removeEventListener('pointerdown', onPointerDown)
      viewport.removeEventListener('keydown', onKeyDown)
      correctionRef.current = null
      viewportRef.current = null
    }
  }, [containerRef, syncCurrentTurn])

  /** 跳到某一轮：用户消息顶部贴视口顶部，与库发完消息后的停靠位置一致 */
  const jumpTo = useCallback((turnId: string) => {
    const viewport = viewportRef.current
    if (!viewport) return
    const offset = anchorOffset(viewport, turnId)
    if (offset === null) return
    correctionRef.current?.stop()
    // viewport 带 scroll-smooth：显式 instant 才是瞬时跳转，不被平滑滚动拖出一段动画
    viewport.scrollTo({ top: jumpScrollTop(viewport.scrollTop, offset), behavior: 'instant' })
    correctionTarget.current = turnId
    heldRef.current = turnId
    setCurrentId(turnId)
    correctionRef.current?.start()
  }, [])

  const handleHover = useCallback((turnId: string) => setHoveredId(turnId), [])
  const handleFocus = useCallback((turnId: string, event: ReactFocusEvent<HTMLButtonElement>) => {
    // 鼠标点击也会聚焦，但不该让卡片在鼠标移开之后还留着：只有键盘聚焦才与悬浮等效
    if (event.currentTarget.matches(':focus-visible')) setFocusedId(turnId)
  }, [])
  const handleBlur = useCallback(
    (turnId: string) => setFocusedId((prev) => (prev === turnId ? null : prev)),
    [],
  )

  /** 漫游 tabindex 的键盘导航：↑ ↓ 在刻度间移动焦点，Home / End 到首尾 */
  const handleKeyDown = (event: ReactKeyboardEvent<HTMLElement>) => {
    if (event.altKey || event.ctrlKey || event.metaKey || event.shiftKey) return
    const move = KEY_MOVES[event.key]
    if (!move) return
    const from = event.target instanceof Element ? event.target.closest<HTMLElement>('[data-turn-id]') : null
    if (!from) return
    event.preventDefault()
    const index = heads.findIndex((head) => head.id === from.dataset.turnId)
    const target = heads[move(index, heads.length - 1)]
    if (!target || target.id === from.dataset.turnId) return
    navRef.current?.querySelector<HTMLElement>(`[data-turn-id="${CSS.escape(target.id)}"]`)?.focus()
  }

  const visible =
    geometry !== null &&
    isRulerVisible({
      turnCount: heads.length,
      scrollable: geometry.scrollable,
      finePointer,
      hasGutter: geometry.hasGutter,
    })
  if (!geometry || !visible) return null

  const turnCount = heads.length
  const pitch = rulerPitch(turnCount, geometry.height)
  // 聚焦与悬浮等效；两者都在时以鼠标所在的为准
  const activeId = hoveredId ?? focusedId
  const activeIndex = activeId === null ? -1 : heads.findIndex((head) => head.id === activeId)
  const tabStopId = focusedId ?? currentId
  const activeHead = activeIndex >= 0 ? heads[activeIndex] : null

  return (
    <nav
      ref={navRef}
      aria-label={threadCopy.rulerNavLabel}
      data-slot="turn-ruler"
      className="pointer-events-none absolute z-20 overflow-hidden"
      style={{ top: geometry.top, left: geometry.left, width: geometry.width, height: geometry.height }}
      onKeyDown={handleKeyDown}
    >
      <div
        className="absolute flex flex-col"
        style={{
          right: geometry.scrollbarWidth + RULER_SCROLLBAR_GAP,
          top: rulerTop(turnCount, pitch, geometry.height),
          width: RULER_HIT_WIDTH,
        }}
        onPointerLeave={() => setHoveredId(null)}
      >
        {heads.map((head, index) => {
          const isCurrent = head.id === currentId
          return (
            <RulerTick
              key={head.id}
              id={head.id}
              label={threadCopy.rulerTurnLabel(index + 1, turnCount, truncate(head.input, RULER_LABEL_INPUT_CHARS))}
              width={tickWidth(index, activeIndex, isCurrent)}
              tone={index === activeIndex ? 'active' : isCurrent ? 'current' : 'normal'}
              current={isCurrent}
              pitch={pitch}
              tabIndex={head.id === tabStopId ? 0 : -1}
              onHover={handleHover}
              onFocus={handleFocus}
              onBlur={handleBlur}
              onJump={jumpTo}
            />
          )
        })}
      </div>
      {activeHead && (
        <TurnRulerPreview
          turnId={activeHead.id}
          input={activeHead.input}
          centerY={tickCenterY(activeIndex, turnCount, pitch, geometry.height)}
          right={geometry.scrollbarWidth + RULER_SCROLLBAR_GAP + RULER_HIT_WIDTH + RULER_CARD_GAP}
          overlayHeight={geometry.height}
        />
      )}
    </nav>
  )
}
