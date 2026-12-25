import { useLayoutEffect, useRef } from 'react'
import { useAuiState } from '@assistant-ui/react'
import { threadCopy } from '../copy'
import { RULER_BODY_CHARS, RULER_INPUT_CHARS, cardTop, collectTurnBody, truncate } from './turn-ruler-model'

type TurnRulerPreviewProps = {
  turnId: string
  /** 这一轮的原话（已转纯文本） */
  input: string
  /** 被悬浮刻度的中心，相对浮层顶部 */
  centerY: number
  /** 卡片右缘，相对浮层右缘 */
  right: number
  /** 浮层高度：卡片上下各留 8px，不超出它 */
  overlayHeight: number
}

/**
 * 刻度尺的悬浮预览卡：上段是这一轮的原话（最多 3 行），下段是助手正文（颜色淡一档，最多 6 行）。
 * 正文只为这一轮订阅——流式生成时只有被悬浮的那张卡片跟着变，刻度列表不动。
 * 卡片不接收鼠标事件，内容已由刻度按钮的可访问名称覆盖，所以对读屏隐藏。
 */
export function TurnRulerPreview({ turnId, input, centerY, right, overlayHeight }: TurnRulerPreviewProps) {
  const body = useAuiState((state) => collectTurnBody(state.thread.messages, turnId))
  const ref = useRef<HTMLDivElement>(null)

  // 卡片高度量出来才能垂直居中并夹进线程区。高度依赖文字换行，只能在提交之后量；
  // 量完直接写 top（不走 state），同一次提交里、首帧画出来之前就位，不会先出现在错的位置再跳一下
  useLayoutEffect(() => {
    const element = ref.current
    if (element) element.style.top = `${cardTop(centerY, element.offsetHeight, overlayHeight)}px`
  })

  return (
    <div
      ref={ref}
      aria-hidden
      data-slot="turn-ruler-preview"
      className="bg-raised border-line text-[length:var(--type-sm)] pointer-events-none absolute w-72 rounded-lg border p-3 leading-[var(--leading-sm)]"
      style={{ right }}
    >
      <p className="text-foreground line-clamp-3 wrap-break-word">{truncate(input, RULER_INPUT_CHARS)}</p>
      <p className="text-muted-foreground border-line mt-2 line-clamp-6 wrap-break-word border-t pt-2">
        {body ? truncate(body, RULER_BODY_CHARS) : threadCopy.rulerNoBody}
      </p>
    </div>
  )
}
