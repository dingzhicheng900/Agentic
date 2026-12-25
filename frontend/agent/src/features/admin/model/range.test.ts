import { describe, expect, it } from 'vitest'
import { adminCopy } from '../copy'
import {
  CUSTOM_RANGE_LIMIT_DAYS,
  MAX_CUSTOM_DAYS,
  addDays,
  daysBetween,
  hasErrors,
  parseDateInput,
  presetRange,
  previousRange,
  toDateInput,
  validateCustomRange,
} from './range'

// 2026-12-16 是周三
const now = new Date(2026, 11, 16, 10, 30).getTime()
const day = (monthIndex: number, date: number) => new Date(2026, monthIndex, date).getTime()
const today = day(11, 16)
const todayInput = '2026-12-16'

describe('addDays / daysBetween', () => {
  it('按日历日偏移，结果归零到当天 00:00', () => {
    expect(addDays(new Date(2026, 11, 16, 15).getTime(), 0)).toBe(today)
    expect(addDays(today, -6)).toBe(day(11, 10))
    expect(addDays(day(11, 1), 40)).toBe(new Date(2027, 0, 10).getTime())
  })

  it('闭区间首尾都算', () => {
    expect(daysBetween(today, today)).toBe(1)
    expect(daysBetween(day(11, 10), today)).toBe(7)
  })
})

describe('presetRange / previousRange', () => {
  it('预设范围截至今天（含）', () => {
    expect(presetRange('7d', now)).toEqual({ start: day(11, 10), end: today })
    expect(presetRange('14d', now)).toEqual({ start: day(11, 3), end: today })
    expect(presetRange('30d', now)).toEqual({ start: day(10, 17), end: today })
  })

  it('上一个周期紧挨在前面、天数相同', () => {
    expect(previousRange({ start: day(11, 10), end: today })).toEqual({
      start: day(11, 3),
      end: day(11, 9),
    })
    expect(previousRange({ start: today, end: today })).toEqual({ start: day(11, 15), end: day(11, 15) })
  })
})

describe('toDateInput / parseDateInput', () => {
  it('互为逆运算（本地日历日）', () => {
    expect(toDateInput(now)).toBe('2026-12-16')
    expect(parseDateInput('2026-12-16')).toBe(today)
    expect(toDateInput(parseDateInput('2026-02-03') ?? 0)).toBe('2026-02-03')
  })

  it('格式不对或不是真实日期时返回 null', () => {
    expect(parseDateInput('')).toBeNull()
    expect(parseDateInput('2026/12/16')).toBeNull()
    expect(parseDateInput('2026-02-30')).toBeNull()
    expect(parseDateInput('2026-13-01')).toBeNull()
  })
})

describe('validateCustomRange', () => {
  it('两端必填', () => {
    expect(validateCustomRange({ start: '', end: '' }, now)).toEqual({
      start: adminCopy.customStartRequired,
      end: adminCopy.customEndRequired,
    })
    expect(validateCustomRange({ start: '', end: '2026-12-16' }, now)).toEqual({
      start: adminCopy.customStartRequired,
    })
  })

  it('结束不能早于开始', () => {
    expect(validateCustomRange({ start: '2026-12-10', end: '2026-12-09' }, now)).toEqual({
      end: adminCopy.customEndBeforeStart,
    })
  })

  it('结束不能晚于今天', () => {
    expect(validateCustomRange({ start: '2026-12-10', end: '2026-12-17' }, now)).toEqual({
      end: adminCopy.customEndAfterToday,
    })
  })

  it('开始不能早于限定天数之前，边界当天可选', () => {
    const earliest = toDateInput(addDays(today, -(CUSTOM_RANGE_LIMIT_DAYS - 1)))
    expect(earliest).toBe('2026-06-20')
    expect(validateCustomRange({ start: '2026-06-19', end: '2026-06-19' }, now)).toEqual({
      start: adminCopy.customStartTooEarly('2026-06-20'),
    })
    expect(hasErrors(validateCustomRange({ start: '2026-06-20', end: '2026-06-20' }, now))).toBe(false)
  })

  it('跨度不能超过上限，正好等于上限可以通过', () => {
    expect(validateCustomRange({ start: '2026-09-17', end: todayInput }, now)).toEqual({
      end: adminCopy.customSpanTooLong(MAX_CUSTOM_DAYS),
    })
    expect(hasErrors(validateCustomRange({ start: '2026-09-18', end: todayInput }, now))).toBe(false)
  })

  it('单字段的问题先报，不叠上跨字段的错误', () => {
    expect(validateCustomRange({ start: '2026-06-01', end: '2026-01-01' }, now)).toEqual({
      start: adminCopy.customStartTooEarly('2026-06-20'),
    })
  })

  it('合法范围没有错误', () => {
    expect(validateCustomRange({ start: '2026-12-01', end: todayInput }, now)).toEqual({})
    expect(hasErrors(validateCustomRange({ start: todayInput, end: todayInput }, now))).toBe(false)
  })
})
