import { describe, expect, it } from 'vitest'
import {
  formatCount,
  formatDuration,
  formatRelativeTime,
  formatSignedPercent,
  startOfLocalDay,
  startOfLocalWeek,
} from './format'

describe('formatDuration', () => {
  it('不足一秒显示毫秒', () => {
    expect(formatDuration(0)).toBe('0ms')
    expect(formatDuration(420)).toBe('420ms')
  })

  it('一分钟以内显示一位小数的秒', () => {
    expect(formatDuration(1234)).toBe('1.2s')
    expect(formatDuration(12_400)).toBe('12.4s')
    expect(formatDuration(59_999)).toBe('60.0s')
  })

  it('超过一分钟显示分秒', () => {
    expect(formatDuration(65_000)).toBe('1 分 5 秒')
  })

  it('非法值给占位符，不显示 NaN', () => {
    expect(formatDuration(Number.NaN)).toBe('—')
    expect(formatDuration(-1)).toBe('—')
  })
})

describe('本地日历边界', () => {
  // 2026-12-09 是周三
  const wednesday = new Date(2026, 11, 9, 15, 30).getTime()

  it('startOfLocalDay 归零到本地当天 00:00', () => {
    expect(startOfLocalDay(wednesday)).toBe(new Date(2026, 11, 9).getTime())
  })

  it('startOfLocalWeek 回到本周一，周日算上一周', () => {
    expect(startOfLocalWeek(wednesday)).toBe(new Date(2026, 11, 7).getTime())
    expect(startOfLocalWeek(new Date(2026, 11, 13, 10).getTime())).toBe(new Date(2026, 11, 7).getTime())
  })
})

describe('formatRelativeTime', () => {
  const now = new Date(2026, 11, 9, 15, 30).getTime()

  it('一分钟内是「刚刚」', () => {
    expect(formatRelativeTime(now - 30_000, now)).toBe('刚刚')
  })

  it('当天按分钟、小时报', () => {
    expect(formatRelativeTime(now - 5 * 60_000, now)).toBe('5 分钟前')
    expect(formatRelativeTime(now - 3 * 3_600_000, now)).toBe('3 小时前')
  })

  it('昨天与更早的日期', () => {
    expect(formatRelativeTime(new Date(2026, 11, 8, 20).getTime(), now)).toBe('昨天')
    expect(formatRelativeTime(new Date(2026, 11, 1).getTime(), now)).toBe('12 月 1 日')
    expect(formatRelativeTime(new Date(2025, 5, 1).getTime(), now)).toBe('2025 年 6 月 1 日')
  })
})

describe('formatCount', () => {
  it('一万以下加千位分隔符', () => {
    expect(formatCount(0)).toBe('0')
    expect(formatCount(999)).toBe('999')
    expect(formatCount(9876)).toBe('9,876')
  })

  it('一万及以上缩成「万」，整数不带小数', () => {
    expect(formatCount(10_000)).toBe('1 万')
    expect(formatCount(12_345)).toBe('1.2 万')
    expect(formatCount(1_234_567)).toBe('123.5 万')
  })

  it('非法值给占位符，不显示 NaN', () => {
    expect(formatCount(Number.NaN)).toBe('—')
  })
})

describe('formatSignedPercent', () => {
  it('正数带加号、负数带减号，保留一位小数', () => {
    expect(formatSignedPercent(0.125)).toBe('+12.5%')
    expect(formatSignedPercent(-0.032)).toBe('-3.2%')
    expect(formatSignedPercent(1)).toBe('+100.0%')
  })

  it('零不带符号', () => {
    expect(formatSignedPercent(0)).toBe('0.0%')
  })
})
