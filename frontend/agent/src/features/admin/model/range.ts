import { startOfLocalDay } from '@/shared/lib/format'
import { adminCopy } from '../copy'
import type { DateRange, RangePreset } from './types'

export const DAY_MS = 86_400_000

/** 自定义范围一次最多跨多少天 */
export const MAX_CUSTOM_DAYS = 90
/** 自定义范围最早能选到多少天前（含今天） */
export const CUSTOM_RANGE_LIMIT_DAYS = 180

export const RANGE_PRESETS: readonly RangePreset[] = ['7d', '14d', '30d']

const PRESET_DAYS: Record<RangePreset, number> = { '7d': 7, '14d': 14, '30d': 30 }

/**
 * 本地日历日偏移：n 可以为负。按日历算而不是加减毫秒，跨夏令时也不会偏出一小时。
 * 例：addDays(startOfLocalDay(now), -6)  →  六天前的 00:00
 */
export function addDays(day: number, count: number): number {
  const date = new Date(day)
  date.setDate(date.getDate() + count)
  date.setHours(0, 0, 0, 0)
  return date.getTime()
}

/** 闭区间跨多少天（首尾都算）：daysBetween(周一, 周一) → 1 */
export function daysBetween(start: number, end: number): number {
  return Math.round((end - start) / DAY_MS) + 1
}

/** 预设范围：截至今天（含）的最近 N 天 */
export function presetRange(preset: RangePreset, now: number = Date.now()): DateRange {
  const end = startOfLocalDay(now)
  return { start: addDays(end, -(PRESET_DAYS[preset] - 1)), end }
}

/** 上一个同长周期：紧挨在 range 之前，天数与 range 相同 */
export function previousRange(range: DateRange): DateRange {
  const span = daysBetween(range.start, range.end)
  return { start: addDays(range.start, -span), end: addDays(range.start, -1) }
}

/** 毫秒时间戳 → 日期输入框的值（yyyy-mm-dd，按本地日历日）：toDateInput(now) → '2026-12-16' */
export function toDateInput(timestamp: number): string {
  const date = new Date(timestamp)
  const pad = (part: number) => String(part).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

/**
 * 日期输入框的值 → 本地当天 00:00 的毫秒时间戳。格式不对或不是真实日期（如 2 月 30 日）返回 null。
 * 例：parseDateInput('2026-12-16') → new Date(2026, 11, 16).getTime()；parseDateInput('2026-02-30') → null
 */
export function parseDateInput(value: string): number | null {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value)
  if (!match) return null
  const year = Number(match[1])
  const month = Number(match[2])
  const day = Number(match[3])
  const date = new Date(year, month - 1, day)
  const isRealDate =
    date.getFullYear() === year && date.getMonth() === month - 1 && date.getDate() === day
  return isRealDate ? date.getTime() : null
}

export type CustomRangeInput = { start: string; end: string }

/** 输入框的值 → 统计范围；任一端解析不出来时为 null */
export function toRange(input: CustomRangeInput): DateRange | null {
  const start = parseDateInput(input.start)
  const end = parseDateInput(input.end)
  return start === null || end === null ? null : { start, end }
}

/** 每个字段的错误文案；没有错误的字段不出现 */
export type CustomRangeErrors = { start?: string; end?: string }

/**
 * 校验自定义范围：两端必填；开始不能早于 CUSTOM_RANGE_LIMIT_DAYS 天前；结束不能晚于今天；
 * 结束不能早于开始；跨度不超过 MAX_CUSTOM_DAYS 天。只看得到单个字段的问题先报，跨字段的问题最后报。
 */
export function validateCustomRange(input: CustomRangeInput, now: number = Date.now()): CustomRangeErrors {
  const errors: CustomRangeErrors = {}
  if (!input.start) errors.start = adminCopy.customStartRequired
  if (!input.end) errors.end = adminCopy.customEndRequired
  if (errors.start || errors.end) return errors

  const start = parseDateInput(input.start)
  const end = parseDateInput(input.end)
  if (start === null) errors.start = adminCopy.customDateInvalid
  if (end === null) errors.end = adminCopy.customDateInvalid
  if (start === null || end === null) return errors

  const today = startOfLocalDay(now)
  if (start < addDays(today, -(CUSTOM_RANGE_LIMIT_DAYS - 1))) {
    errors.start = adminCopy.customStartTooEarly(toDateInput(addDays(today, -(CUSTOM_RANGE_LIMIT_DAYS - 1))))
  }
  if (end > today) errors.end = adminCopy.customEndAfterToday
  if (errors.start || errors.end) return errors

  if (end < start) errors.end = adminCopy.customEndBeforeStart
  else if (daysBetween(start, end) > MAX_CUSTOM_DAYS) errors.end = adminCopy.customSpanTooLong(MAX_CUSTOM_DAYS)
  return errors
}

/** 校验结果里是否有任何错误 */
export function hasErrors(errors: CustomRangeErrors): boolean {
  return errors.start !== undefined || errors.end !== undefined
}
