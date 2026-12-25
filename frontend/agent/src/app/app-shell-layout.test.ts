import { describe, expect, it } from 'vitest'
import shellSource from './AppShell.tsx?raw'
import homeSource from '../features/home/HomePage.tsx?raw'
import threadSource from '../features/thread/SessionThread.tsx?raw'
import {
  homeCenterClass,
  homeScrollClass,
  shellColumnClass,
  shellMainClass,
  shellRootClass,
} from '@/shared/constants/layout'

/**
 * 防回归：长消息把 composer 顶出首屏的 P0（交接书 §3.4）靠这条高度链收口——
 * AppShell 外框 h-dvh + overflow-hidden、中间两层 column flex min-h-0，registry 的 ThreadPrimitive.Viewport 才是唯一滚动容器。
 * column flex 子项默认 min-height: auto，任何一层漏掉 min-h-0 都会让长内容把盒子顶高、退化成整页滚动。
 * 类名契约集中在 shared/constants/layout.ts，AppShell / HomePage 的 JSX 引用常量；本测试覆盖三件事：
 * ① 常量上的契约类名；② JSX 确实引用这些常量（防止改回字面类名或漏接）；③ SessionThread 那层 wrapper 未被误删。
 * 不覆盖：真实浏览器的布局计算（由 616px 视口截图取证）与 registry 内部的 Root/Viewport/Footer 链。
 */
describe('主界面高度链（P0 防回归）', () => {
  it('契约类名：外框收口滚动、中间两层 min-h-0、首页内部滚且居中不裁顶', () => {
    expect(shellRootClass).toContain('h-dvh')
    expect(shellRootClass).toContain('overflow-hidden')
    expect(shellColumnClass).toContain('min-h-0')
    expect(shellMainClass).toContain('min-h-0')
    expect(homeScrollClass).toContain('min-h-0')
    expect(homeScrollClass).toContain('overflow-y-auto')
    expect(homeCenterClass).toContain('m-auto')
    expect(homeCenterClass).not.toContain('justify-center')
  })

  it('AppShell / HomePage 的 JSX 确实引用这些常量', () => {
    expect(shellSource).toContain('className={shellRootClass}')
    expect(shellSource).toContain('className={shellColumnClass}')
    expect(shellSource).toContain('className={shellMainClass}')
    expect(homeSource).toContain('className={homeScrollClass}')
    expect(homeSource).toContain('className={homeCenterClass}')
  })

  it('SessionThread 那层 wrapper 保持 min-h-0', () => {
    expect(threadSource).toMatch(/flex min-h-0 flex-1 flex-col/)
  })
})
