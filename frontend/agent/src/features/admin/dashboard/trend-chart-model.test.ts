import { describe, expect, it } from 'vitest'
import type { DayPoint } from '../model/types'
import {
  CHART_MARGIN,
  buildChartGeometry,
  formatDayLabel,
  formatTick,
  labelOffset,
  niceScale,
} from './trend-chart-model'

const today = new Date(2026, 11, 16).getTime()
const DAY_MS = 86_400_000

const point = (day: number, sessions: number, messages: number): DayPoint => ({
  day,
  sessions,
  messages,
  activeUsers: 1,
  toolCalls: 0,
  tools: {},
})

describe('niceScale', () => {
  it('步长落在 1 / 2 / 2.5 / 5 的量级上，最大值盖住输入', () => {
    expect(niceScale(57)).toEqual({ max: 60, step: 20, ticks: [0, 20, 40, 60] })
    expect(niceScale(40)).toEqual({ max: 40, step: 10, ticks: [0, 10, 20, 30, 40] })
    expect(niceScale(100)).toEqual({ max: 100, step: 25, ticks: [0, 25, 50, 75, 100] })
    expect(niceScale(9)).toEqual({ max: 10, step: 2.5, ticks: [0, 2.5, 5, 7.5, 10] })
    expect(niceScale(3)).toEqual({ max: 3, step: 1, ticks: [0, 1, 2, 3] })
  })

  it('最大值不是整数也能盖住', () => {
    expect(niceScale(1234.5).max).toBeGreaterThanOrEqual(1234.5)
    expect(niceScale(1234.5).step).toBe(500)
  })

  it('输入为 0 或负数时给一条 0..tickCount 的默认数轴', () => {
    expect(niceScale(0)).toEqual({ max: 4, step: 1, ticks: [0, 1, 2, 3, 4] })
    expect(niceScale(-5, 2).max).toBe(2)
  })
})

describe('formatTick / formatDayLabel / labelOffset', () => {
  it('刻度：整数照写，小数一位', () => {
    expect(formatTick(20)).toBe('20')
    expect(formatTick(2.5)).toBe('2.5')
  })

  it('日期用「月/日」', () => {
    expect(formatDayLabel(today)).toBe('12/16')
    expect(formatDayLabel(new Date(2027, 0, 3).getTime())).toBe('1/3')
  })

  it('标注起点让最后一个点一定被标到', () => {
    expect(labelOffset(30, 4)).toBe(1)
    expect(labelOffset(7, 1)).toBe(0)
    expect(labelOffset(14, 2)).toBe(1)
    expect(labelOffset(0, 4)).toBe(0)
  })
})

describe('buildChartGeometry', () => {
  const points = [point(today - 2 * DAY_MS, 10, 30), point(today - DAY_MS, 20, 50), point(today, 5, 12)]

  it('柱与折线都落在绘图区内，数量与数据点一致', () => {
    const geometry = buildChartGeometry(points, 600, 264, today)
    expect(geometry.bars).toHaveLength(3)
    expect(geometry.line).toHaveLength(3)
    for (const bar of geometry.bars) {
      expect(bar.x).toBeGreaterThanOrEqual(geometry.plot.x)
      expect(bar.x + bar.width).toBeLessThanOrEqual(geometry.plot.x + geometry.plot.width)
      expect(bar.y).toBeGreaterThanOrEqual(geometry.plot.y)
      expect(bar.y + bar.height).toBeCloseTo(geometry.plot.y + geometry.plot.height)
    }
    for (const dot of geometry.line) {
      expect(dot.y).toBeGreaterThanOrEqual(geometry.plot.y)
      expect(dot.y).toBeLessThanOrEqual(geometry.plot.y + geometry.plot.height)
    }
  })

  it('柱高按对话数成比例，折线按消息数成比例', () => {
    const geometry = buildChartGeometry(points, 600, 264, today)
    const heights = geometry.bars.map((bar) => bar.height)
    expect(heights[1]).toBeCloseTo(heights[0] * 2)
    expect(heights[2]).toBeCloseTo(heights[0] / 2)
    const rises = geometry.line.map((dot) => geometry.plot.y + geometry.plot.height - dot.y)
    expect(rises[1] / rises[0]).toBeCloseTo(50 / 30)
  })

  it('只有今天那一个点被标成进行中', () => {
    const geometry = buildChartGeometry(points, 600, 264, today)
    expect(geometry.bars.map((bar) => bar.isToday)).toEqual([false, false, true])
    expect(geometry.line.map((dot) => dot.isToday)).toEqual([false, false, true])
  })

  it('点数少时每个点都标日期，今天显示为「今天」', () => {
    const geometry = buildChartGeometry(points, 600, 264, today)
    expect(geometry.xLabels.map((label) => label.text)).toEqual(['12/14', '12/15', '今天'])
  })

  it('点数多时每隔几个标一个，最后一个一定被标到', () => {
    const many = Array.from({ length: 30 }, (_, index) => point(today - (29 - index) * DAY_MS, 1, 1))
    const labels = buildChartGeometry(many, 900, 264, today).xLabels
    expect(labels.length).toBeLessThan(12)
    expect(labels[labels.length - 1].text).toBe('今天')
    expect(labels[labels.length - 1].isToday).toBe(true)
  })

  it('没有数据时绘图区照常存在，不产生任何图形', () => {
    const geometry = buildChartGeometry([], 600, 264, today)
    expect(geometry.plot).toEqual({
      x: CHART_MARGIN.left,
      y: CHART_MARGIN.top,
      width: 600 - CHART_MARGIN.left - CHART_MARGIN.right,
      height: 264 - CHART_MARGIN.top - CHART_MARGIN.bottom,
    })
    expect(geometry.bars).toEqual([])
    expect(geometry.line).toEqual([])
    expect(geometry.xLabels).toEqual([])
  })
})
