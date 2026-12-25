import { describe, expect, it } from 'vitest'
import threadRegistry from '@/components/assistant-ui/elements/thread.aui.tsx?raw'
import sessionThread from './SessionThread.tsx?raw'

/**
 * 会话刻度尺（parts/TurnRuler.tsx）不改 registry，靠的是 registry / assistant-ui 已有的 DOM 标记：
 * 滚动容器 `[data-slot="aui_thread-viewport"]`、每轮的锚点 `[data-message-id]`。
 * 重新拉 registry 之后这些标记一旦改名，刻度尺不会报错，只会静默消失——所以盯着源码。
 * 不覆盖：浏览器里的真实布局与跳转落点（要开真实长会话实测）。
 */

/** 取 <Tag ...> 的开标签文本；属性顺序变了也不影响断言 */
const openingTag = (source: string, tag: string): string => {
  const start = source.indexOf(`<${tag}`)
  if (start < 0) return ''
  const end = source.indexOf('>', start)
  return end < 0 ? '' : source.slice(start, end + 1)
}

describe('刻度尺依赖的 registry DOM 契约', () => {
  it('滚动容器仍带 data-slot="aui_thread-viewport"，且它自己就是滚动容器', () => {
    const viewport = openingTag(threadRegistry, 'ThreadPrimitive.Viewport')

    expect(viewport).not.toBe('')
    expect(viewport).toContain('data-slot="aui_thread-viewport"')
    // 刻度尺的跳转把用户消息贴到视口顶部，量的是这个元素的滚动位置
    expect(viewport).toContain('overflow-y-scroll')
  })

  it('视口仍是 turnAnchor="top"：刻度尺的落点要与库发完消息后的停靠位置一致', () => {
    expect(openingTag(threadRegistry, 'ThreadPrimitive.Viewport')).toContain('turnAnchor="top"')
  })

  it('用户消息的根节点仍是 MessagePrimitive.Root（data-message-id 的来源）', () => {
    const start = threadRegistry.indexOf('const UserMessage')
    const block = start < 0 ? '' : threadRegistry.slice(start, threadRegistry.indexOf('data-role="user"', start))

    expect(block).not.toBe('')
    expect(block).toContain('<MessagePrimitive.Root')
  })
})

describe('SessionThread 挂载刻度尺', () => {
  it('线程区外框带 relative（刻度尺的定位参照），高度链类名不变', () => {
    expect(sessionThread).toContain('className="relative flex min-h-0 flex-1 flex-col"')
  })

  it('<TurnRuler /> 是 <Thread> 的兄弟，挂在线程区外框里', () => {
    expect(sessionThread).toMatch(
      /<div ref=\{wrapperRef\} className="relative flex min-h-0 flex-1 flex-col">\s*<Thread [\s\S]*?<TurnRuler containerRef=\{wrapperRef\} \/>\s*<\/div>/,
    )
    expect(sessionThread).toContain(`import { TurnRuler } from './parts/TurnRuler'`)
  })
})
