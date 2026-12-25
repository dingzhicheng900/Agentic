/**
 * 主屏高度链约定（长消息把输入框顶出首屏的 P0 回归预防）。
 *
 * 全应用是一个 h-dvh 且不滚动的外框，唯一滚动容器是 registry 的 ThreadPrimitive.Viewport（消息区内部滚动），
 * 首页空态自己内部滚。column flex 的子项默认 min-height: auto：长消息会把 main 顶高、溢出外层 h-dvh 盒子，
 * 链路上又没有 overflow 收口时退化成整页滚动，Viewport 的 overflow-y-scroll 与输入台的 sticky bottom-0 全部失效。
 * 所以外框必须 overflow-hidden、中间两层 column flex 必须 min-h-0。AppShell 与 HomePage 直接引用这里的常量，
 * 类名契约由同目录 layout.test.ts 固化；改这条链要同步改测试。
 */

/** AppShell 外框：视口高 + 收口滚动（页面本身不滚） */
export const shellRootClass = 'bg-background flex h-dvh overflow-hidden'

/** AppShell 中间 column 层：min-h-0 允许子项（main）比内容矮 */
export const shellColumnClass = 'flex min-h-0 min-w-0 flex-1 flex-col'

/** AppShell 的 main：同上，长消息只顶高消息区内部 */
export const shellMainClass = 'flex min-h-0 min-w-0 flex-1 flex-col'

/** 首页空态的滚动容器：内容超高时内部滚，不顶破外框 */
export const homeScrollClass = 'flex min-h-0 flex-1 flex-col overflow-y-auto'

/**
 * 首页空态的居中包装：m-auto 有余量时垂直居中，溢出时外边距收成 0、从顶部开始滚，
 * 不像 justify-center 那样把超出部分裁到滚不到的地方。
 */
export const homeCenterClass = 'm-auto flex w-full flex-col items-center gap-6 px-4 py-6'
