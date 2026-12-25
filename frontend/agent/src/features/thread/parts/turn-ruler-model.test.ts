import { describe, expect, it } from 'vitest'
import {
  CORRECTION_MAX_FRAMES,
  CORRECTION_STABLE_FRAMES,
  RULER_CARD_EDGE,
  RULER_MIN_GUTTER,
  RULER_PITCH_MAX,
  RULER_PITCH_MIN,
  RULER_TICK_ACTIVE,
  cardTop,
  collectTurnBody,
  collectTurnHeads,
  createJumpCorrection,
  hasRulerGutter,
  isRulerVisible,
  jumpScrollTop,
  pickCurrentTurn,
  plainText,
  rulerPitch,
  tickCenterY,
  tickWidth,
  truncate,
  type CorrectionReason,
  type JumpCorrectionPort,
  type TurnSource,
} from './turn-ruler-model'

const text = (body: string) => ({ type: 'text', text: body })
const user = (id: string, body = `提问 ${id}`): TurnSource => ({ id, role: 'user', content: [text(body)] })
const assistant = (id: string, body: string): TurnSource => ({ id, role: 'assistant', content: [text(body)] })
const system = (id: string): TurnSource => ({ id, role: 'system', content: [text('系统提示')] })

/** 把两个生产函数拼成 { id, input, body }[]，只为断言轮次配对 */
const collectTurns = (messages: TurnSource[]) =>
  collectTurnHeads(messages).map((head) => ({ ...head, body: collectTurnBody(messages, head.id) }))

describe('轮次配对', () => {
  it('遇到 user 开新一轮，其后的 assistant 正文并入这一轮', () => {
    const turns = collectTurns([
      user('u1', '第一问'),
      assistant('a1', '第一答'),
      user('u2', '第二问'),
      assistant('a2', '第二答'),
    ])

    expect(turns).toEqual([
      { id: 'u1', input: '第一问', body: '第一答' },
      { id: 'u2', input: '第二问', body: '第二答' },
    ])
  })

  it('只有提问没有回复时 body 为空串', () => {
    expect(collectTurns([user('u1'), assistant('a1', '答'), user('u2')])).toEqual([
      { id: 'u1', input: '提问 u1', body: '答' },
      { id: 'u2', input: '提问 u2', body: '' },
    ])
  })

  it('连续两条 assistant 消息并作同一段正文；system 忽略', () => {
    const turns = collectTurns([system('s0'), user('u1'), assistant('a1', '上半'), system('s1'), assistant('a2', '下半')])

    expect(turns).toEqual([{ id: 'u1', input: '提问 u1', body: '上半 下半' }])
  })

  it('思考和工具调用不入正文，只算 text part', () => {
    const messages: TurnSource[] = [
      user('u1'),
      {
        id: 'a1',
        role: 'assistant',
        content: [
          { type: 'reasoning', text: '让我想想' },
          { type: 'tool-call' },
          text('工具跑完了'),
          { type: 'text', text: '**结论**如下' },
        ],
      },
    ]

    expect(collectTurnBody(messages, 'u1')).toBe('工具跑完了 结论如下')
  })

  it('正文到下一条提问为止；不认识的轮次给空串', () => {
    const messages = [user('u1'), assistant('a1', '答一'), user('u2'), assistant('a2', '答二')]

    expect(collectTurnBody(messages, 'u1')).toBe('答一')
    expect(collectTurnBody(messages, 'nope')).toBe('')
    expect(collectTurnHeads(messages).map((head) => head.id)).toEqual(['u1', 'u2'])
  })

  it('原话与正文都转成预览纯文本', () => {
    const turns = collectTurns([
      user('u1', '- **先看**[文档](https://example.com)'),
      assistant('a1', '## 结论\n```js\nrun()\n```'),
    ])

    expect(turns).toEqual([{ id: 'u1', input: '先看文档', body: '结论 run()' }])
  })
})

describe('plainText', () => {
  it('去掉代码围栏行和语言标注，代码内容保留', () => {
    const markdown = ['先安装：', '```bash', 'npm install', 'npm run dev', '```', '再启动。'].join('\n')

    expect(plainText(markdown)).toBe('先安装： npm install npm run dev 再启动。')
  })

  it('围栏里的 # 和 - 不当成标题 / 列表标记', () => {
    expect(plainText('```python\n# 注释\n- 不是列表\n```')).toBe('# 注释 - 不是列表')
    // 引用里的围栏
    expect(plainText('> 前言\n> ```sh\n> # echo hi\n> ```\n> 后记')).toBe('前言 # echo hi 后记')
  })

  it('去掉行首的标题、列表、引用标记（含嵌套）', () => {
    expect(plainText('## 怎么跑起来')).toBe('怎么跑起来')
    expect(plainText('### 标题 ###')).toBe('标题')
    expect(plainText('- 第一项\n2. 第二项\n> 引用的话\n> - 引用里的列表')).toBe('第一项 第二项 引用的话 引用里的列表')
    expect(plainText('- [x] 已完成\n- [ ] 待办')).toBe('已完成 待办')
  })

  it('加粗与删除线只去符号，不配对的保留', () => {
    expect(plainText('这是**重点**内容')).toBe('这是重点内容')
    expect(plainText('~~作废~~ 保留')).toBe('作废 保留')
    expect(plainText('2**10 是幂运算')).toBe('2**10 是幂运算')
    expect(plainText('__init__ 与 snake_case 不动')).toBe('__init__ 与 snake_case 不动')
  })

  it('链接和图片只留文字', () => {
    expect(plainText('见[文档](https://example.com/a)和![示意图](a.png)')).toBe('见文档和示意图')
    expect(plainText('[![封面](c.png)](https://example.com)')).toBe('封面')
  })

  it('行内代码只去反引号，里面的内容不被其它规则碰到', () => {
    expect(plainText('运行 `npm run dev`')).toBe('运行 npm run dev')
    expect(plainText('用 `**kwargs` 和 `**options` 接收参数')).toBe('用 **kwargs 和 **options 接收参数')
    expect(plainText('管道 `cat a | grep b | wc -l`')).toBe('管道 cat a | grep b | wc -l')
  })

  it('表格：分隔行丢掉，其余行把竖线换成空格；单独一个竖线不算表格', () => {
    const table = ['| 名称 | 说明 |', '| --- | :---: |', '| a | b |'].join('\n')

    expect(plainText(table)).toBe('名称 说明 a b')
    expect(plainText('执行 a | b 这种写法')).toBe('执行 a | b 这种写法')
  })

  it('分隔线不进预览；行尾的 C# 不被当成标题结束符', () => {
    expect(plainText('上\n---\n下\n***\n===')).toBe('上 下')
    expect(plainText('语言选 C#')).toBe('语言选 C#')
    expect(plainText('3.14 不是列表')).toBe('3.14 不是列表')
  })

  it('连续空白折叠成单空格，兼容 CRLF；空输入给空串', () => {
    expect(plainText('  多个   空格\t和\n\r\n换行  ')).toBe('多个 空格 和 换行')
    expect(plainText('')).toBe('')
  })
})

describe('truncate', () => {
  it('不超长原样返回；超长按字符截断', () => {
    expect(truncate('abc', 3)).toBe('abc')
    expect(truncate('abcdef', 3)).toBe('abc')
    expect(truncate('中文截断', 2)).toBe('中文')
  })

  it('截断点落在 emoji 的代理对中间时不切坏', () => {
    expect(truncate('😀😀😀', 3)).toBe('😀😀')
    expect(truncate('中😀文😀字', 3)).toBe('中😀文')
    // 上限 3：取到的第 3 个「字符」是半个代理对，丢掉它，宁可短一个
    expect(truncate('😀😀😀', 2)).not.toMatch(/[\uD800-\uDBFF](?![\uDC00-\uDFFF])/)
  })
})

describe('出现条件', () => {
  const visible = (overrides: Partial<Parameters<typeof isRulerVisible>[0]> = {}) =>
    isRulerVisible({ turnCount: 3, scrollable: true, finePointer: true, hasGutter: true, ...overrides })

  it('四个条件全满足才显示', () => {
    expect(visible()).toBe(true)
    expect(visible({ turnCount: 1 })).toBe(false)
    expect(visible({ scrollable: false })).toBe(false)
    expect(visible({ finePointer: false })).toBe(false)
    expect(visible({ hasGutter: false })).toBe(false)
  })

  it('留白按 (视口内容宽 − 正文列宽) / 2 算，达到 48px 才够', () => {
    expect(hasRulerGutter(704 + RULER_MIN_GUTTER * 2, 704)).toBe(true)
    expect(hasRulerGutter(704 + RULER_MIN_GUTTER * 2 - 1, 704)).toBe(false)
    // 正文列比视口窄不了多少（窄窗口）时不显示
    expect(hasRulerGutter(704, 704)).toBe(false)
  })
})

describe('刻度布局', () => {
  const height = 900

  it('轮少时间距是 14px，可用高度不够时按 floor 收密', () => {
    expect(rulerPitch(2, height)).toBe(RULER_PITCH_MAX)
    // 可用高度 852：60 轮正好 14.2 → 14，61 轮开始收密
    expect(rulerPitch(60, height)).toBe(14)
    expect(rulerPitch(61, height)).toBe(13)
    expect(rulerPitch(120, height)).toBe(7)
  })

  it('间距下限 2px；视口太矮、没有轮次时的兜底', () => {
    // 852 / 427 = 2，再多是 1 → 夹到下限
    expect(rulerPitch(427, height)).toBe(2)
    expect(rulerPitch(428, height)).toBe(RULER_PITCH_MIN)
    expect(rulerPitch(3000, height)).toBe(RULER_PITCH_MIN)
    expect(rulerPitch(5, 10)).toBe(RULER_PITCH_MIN)
    expect(rulerPitch(0, height)).toBe(RULER_PITCH_MAX)
  })

  it('刻度宽度：被悬浮 20，邻居 14 / 9，其余 6', () => {
    const widths = (activeIndex: number | null, currentIndex: number | null = null) =>
      Array.from({ length: 7 }, (_, index) => tickWidth(index, activeIndex, index === currentIndex))

    expect(widths(null)).toEqual([6, 6, 6, 6, 6, 6, 6])
    expect(widths(3)).toEqual([6, 9, 14, RULER_TICK_ACTIVE, 14, 9, 6])
    // 首尾不回绕
    expect(widths(0)).toEqual([RULER_TICK_ACTIVE, 14, 9, 6, 6, 6, 6])
  })

  it('当前轮 9px；悬浮别处时保持不短于 9px', () => {
    expect(Array.from({ length: 5 }, (_, index) => tickWidth(index, null, index === 2))).toEqual([6, 6, 9, 6, 6])
    expect(Array.from({ length: 5 }, (_, index) => tickWidth(index, 0, index === 3))).toEqual([20, 14, 9, 9, 6])
  })

  it('刻度中心：整列垂直居中，越往下越新', () => {
    const pitch = rulerPitch(3, height)
    const centers = [0, 1, 2].map((index) => tickCenterY(index, 3, pitch, height))

    expect(centers).toEqual([height / 2 - pitch, height / 2, height / 2 + pitch])
  })

  it('预览卡垂直居中于刻度，上下不超出线程区（各留 8px）', () => {
    // 居中
    expect(cardTop(400, 120, 900)).toBe(400 - 60)
    // 贴近顶部：夹到 8px
    expect(cardTop(40, 120, 900)).toBe(RULER_CARD_EDGE)
    // 贴近底部：底边夹到 线程区高度 − 8
    expect(cardTop(870, 120, 900)).toBe(900 - RULER_CARD_EDGE - 120)
    // 卡片比线程区还高：顶对齐到 8px，不至于被夹成负值
    expect(cardTop(300, 1000, 900)).toBe(RULER_CARD_EDGE)
  })
})

describe('当前轮三条规则', () => {
  const ids = ['t1', 't2', 't3', 't4']

  it('规则 1：顶部已经在视口顶部或其上方的最后一轮', () => {
    // t2 已过顶，t3 的提问还在视口下方 80px
    expect(pickCurrentTurn(ids, [-900, -200, 80, 1500], { isAtBottom: false, heldId: null })).toBe('t2')
    // 恰好贴顶（容差 1px 内）算已经在顶部
    expect(pickCurrentTurn(ids, [-900, -200, 0.4, 1500], { isAtBottom: false, heldId: null })).toBe('t3')
    expect(pickCurrentTurn(ids, [-900, -200, 1.4, 1500], { isAtBottom: false, heldId: null })).toBe('t2')
  })

  it('规则 1 兜底：滚到最上面、一轮都还没贴顶时指第一轮', () => {
    expect(pickCurrentTurn(ids, [16, 900, 1900, 2900], { isAtBottom: false, heldId: null })).toBe('t1')
  })

  it('规则 2：已滚到底指最后一轮，哪怕它的提问还在视口中下部', () => {
    expect(pickCurrentTurn(ids, [-3900, -3000, -2000, 300], { isAtBottom: true, heldId: null })).toBe('t4')
  })

  it('规则 3：刚跳转完保持被跳到的那一轮，优先于「滚到底」', () => {
    // 跳到倒数第二轮，同时又滚到了底：不能跳成 t4
    expect(pickCurrentTurn(ids, [-3900, -3000, 0, 300], { isAtBottom: true, heldId: 't3' })).toBe('t3')
    expect(pickCurrentTurn(ids, [-3900, -3000, 0, 300], { isAtBottom: false, heldId: 't3' })).toBe('t3')
  })

  it('保持的那一轮已经不在了就回到前两条规则；没有轮次给 null', () => {
    expect(pickCurrentTurn(ids, [-3900, -3000, 0, 300], { isAtBottom: true, heldId: 'gone' })).toBe('t4')
    expect(pickCurrentTurn([], [], { isAtBottom: true, heldId: null })).toBeNull()
  })
})

describe('跳转位置', () => {
  it('目标 = 当前滚动位置 + 用户消息此刻距视口顶部的偏移', () => {
    // 目标在视口上方 800px
    expect(jumpScrollTop(5000, -800)).toBe(4200)
    // 目标在视口下方 300px
    expect(jumpScrollTop(5000, 300)).toBe(5300)
  })

  it('不会算出负的滚动位置', () => {
    expect(jumpScrollTop(100, -800)).toBe(0)
  })
})

describe('跳转后的校正循环', () => {
  type Snapshot = NonNullable<ReturnType<JumpCorrectionPort['measure']>>

  /** 假的帧调度器与滚动端口：测试里手动 flush 一帧 */
  function createHarness(
    custom: Partial<Pick<JumpCorrectionPort, 'measure' | 'scrollTo'>> = {},
    initial: Snapshot = { delta: 0, scrollTop: 1000, canCorrect: true },
  ) {
    let snapshot: Snapshot | null = initial
    const callbacks = new Map<number, () => void>()
    const scrolls: number[] = []
    const settled: CorrectionReason[] = []
    const correction = createJumpCorrection({
      measure: custom.measure ?? (() => snapshot),
      scrollTo: (top) => {
        scrolls.push(top)
        if (custom.scrollTo) custom.scrollTo(top)
        else if (snapshot) snapshot = { ...snapshot, scrollTop: top, delta: 0 }
      },
      requestFrame: (callback) => {
        const handle = callbacks.size + 1
        callbacks.set(handle, callback)
        return handle
      },
      cancelFrame: (handle) => {
        callbacks.delete(handle)
      },
      onSettle: (reason) => settled.push(reason),
    })
    /** 跑完当前排队的这一帧 */
    const flush = () => {
      const pending = [...callbacks.values()]
      callbacks.clear()
      for (const callback of pending) callback()
    }
    /** 一直跑到循环结束（留出上限，测试写错时也不会挂死） */
    const runToEnd = () => {
      for (let index = 0; index < CORRECTION_MAX_FRAMES + 2 && settled.length === 0; index += 1) flush()
    }
    return { correction, flush, runToEnd, scrolls, settled, set: (next: Snapshot | null) => void (snapshot = next) }
  }

  it('目标被顶走时按偏移修正，稳定若干帧后停（stable）', () => {
    const world = createHarness()
    world.correction.start()
    expect(world.correction.isActive()).toBe(true)

    // 第 1 帧：稳定；之后上方内容渲染出来，把目标顶下去 300px
    world.flush()
    world.set({ delta: 300, scrollTop: 1000, canCorrect: true })
    world.flush()

    expect(world.scrolls).toEqual([1300])
    expect(world.settled).toEqual([])

    world.runToEnd()

    expect(world.scrolls).toEqual([1300])
    expect(world.settled).toEqual(['stable'])
    expect(world.correction.isActive()).toBe(false)
  })

  it('贴着滚动边界修不动时不算未稳定，也不会反复空修', () => {
    // 目标在视口上方 40px，但已经滚到最顶，修不动
    const top = createHarness({}, { delta: -40, scrollTop: 0, canCorrect: false })
    top.correction.start()
    top.runToEnd()

    expect(top.scrolls).toEqual([])
    expect(top.settled).toEqual(['stable'])

    // 目标在视口下方 40px，且已滚到底：同样修不动
    const bottom = createHarness({}, { delta: 40, scrollTop: 9500, canCorrect: false })
    bottom.correction.start()
    bottom.runToEnd()

    expect(bottom.scrolls).toEqual([])
    expect(bottom.settled).toEqual(['stable'])
  })

  it('稳定帧数要连续：中途又被顶走就重新数', () => {
    const world = createHarness()
    world.correction.start()

    for (let index = 0; index < CORRECTION_STABLE_FRAMES - 1; index += 1) world.flush()
    expect(world.settled).toEqual([])

    // 还差一帧就稳定时又被顶走
    world.set({ delta: 5, scrollTop: 1000, canCorrect: true })
    world.flush()
    expect(world.scrolls).toEqual([1005])

    for (let index = 0; index < CORRECTION_STABLE_FRAMES - 1; index += 1) world.flush()
    expect(world.settled).toEqual([])

    world.runToEnd()
    expect(world.settled).toEqual(['stable'])
  })

  it('位置一直不稳时盯到帧数上限就停（capped）', () => {
    let current = 100
    // 每帧都被顶回去 3px：永远稳定不下来
    const world = createHarness({
      measure: () => ({ delta: 3, scrollTop: current, canCorrect: true }),
      scrollTo: (top) => void (current = top),
    })
    world.correction.start()

    for (let index = 0; index < CORRECTION_MAX_FRAMES; index += 1) world.flush()

    expect(world.settled).toEqual(['capped'])
    expect(world.scrolls).toHaveLength(CORRECTION_MAX_FRAMES)
    expect(world.correction.isActive()).toBe(false)
  })

  it('滚动位置变了而目标跟着反向偏移 = 别人在滚：立刻停（interrupted），不把它拽回来', () => {
    // 用户往上滚了 200px：滚动位置少了 200，目标落到视口下方 200px
    const user = createHarness()
    user.correction.start()
    user.flush()
    user.set({ delta: 200, scrollTop: 800, canCorrect: true })
    user.flush()

    expect(user.scrolls).toEqual([])
    expect(user.settled).toEqual(['interrupted'])

    // 库的自动滚动往下滚也一样
    const library = createHarness()
    library.correction.start()
    library.flush()
    library.set({ delta: -600, scrollTop: 1600, canCorrect: true })
    library.flush()

    expect(library.scrolls).toEqual([])
    expect(library.settled).toEqual(['interrupted'])
  })

  it('浏览器的滚动锚定调整不算外部滚动：滚动位置和目标一起变，目标仍在顶部', () => {
    const world = createHarness()
    world.correction.start()
    world.flush()

    // 上方内容长高 300px，浏览器自己把滚动位置加 300，目标没动
    world.set({ delta: 0, scrollTop: 1300, canCorrect: true })
    world.flush()

    expect(world.settled).toEqual([])
    expect(world.scrolls).toEqual([])
    world.runToEnd()
    expect(world.settled).toEqual(['stable'])
  })

  it('修正后读回实际滚动位置作基准：被滚动边界夹住也不会误判成外部滚动', () => {
    // 目标偏 500，但离滚动底边只剩 100：想到 10000，实际被夹到 9900，目标还差 400
    let state: Snapshot = { delta: 500, scrollTop: 9500, canCorrect: true }
    const world = createHarness({
      measure: () => state,
      scrollTo: (top) => void (state = { delta: 400, scrollTop: Math.min(top, 9900), canCorrect: true }),
    })
    world.correction.start()

    world.flush() // 修正一次，读回被夹住的 9900
    world.flush() // 以 9900 为基准：滚动位置没变，不是外部滚动

    expect(world.scrolls).toEqual([10000, 10300])
    expect(world.settled).toEqual([])
  })

  it('目标节点不在了就停（lost）', () => {
    const world = createHarness()
    world.correction.start()
    world.set(null)
    world.flush()

    expect(world.settled).toEqual(['lost'])
    expect(world.correction.isActive()).toBe(false)
  })

  it('stop() 静默停止（用户自己滚动时用），再次 start() 从头开始', () => {
    const world = createHarness()
    world.correction.start()
    expect(world.correction.isActive()).toBe(true)

    world.correction.stop()
    world.flush()

    expect(world.correction.isActive()).toBe(false)
    expect(world.settled).toEqual([])

    world.correction.start()
    world.runToEnd()
    expect(world.settled).toEqual(['stable'])
  })

  it('settle 只回调一次，回调之后不再排帧', () => {
    const world = createHarness({}, { delta: 0, scrollTop: 0, canCorrect: true })
    world.correction.start()
    world.runToEnd()
    world.flush()

    expect(world.settled).toEqual(['stable'])
  })
})
