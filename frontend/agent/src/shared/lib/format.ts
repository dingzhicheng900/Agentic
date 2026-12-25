/** 毫秒时长 → 「850ms」/「12.4s」/「2 分 5 秒」；进行中传 Date.now() - startedAt 即可实时跳动 */
export function formatDuration(ms: number): string {
  if (!Number.isFinite(ms) || ms < 0) return '—'
  if (ms < 1000) return `${Math.round(ms)}ms`
  if (ms < 60_000) return `${(ms / 1000).toFixed(1)}s`
  const minutes = Math.floor(ms / 60_000)
  const seconds = Math.round((ms % 60_000) / 1000)
  return `${minutes} 分 ${seconds} 秒`
}

/** 本地时区的当天 00:00（毫秒时间戳）；分组一律按本地日历日算，不做 UTC 偏移 */
export function startOfLocalDay(timestamp: number): number {
  const date = new Date(timestamp)
  date.setHours(0, 0, 0, 0)
  return date.getTime()
}

/** 本地时区的本周一 00:00（周日算上一周的最后一天） */
export function startOfLocalWeek(timestamp: number): number {
  const dayStart = startOfLocalDay(timestamp)
  const weekday = new Date(dayStart).getDay()
  const daysSinceMonday = (weekday + 6) % 7
  return dayStart - daysSinceMonday * 86_400_000
}

/** 时间戳 → 相对时间：刚刚 / N 分钟前 / N 小时前 / 昨天 / M 月 D 日 / YYYY 年 M 月 D 日 */
export function formatRelativeTime(timestamp: number, now: number = Date.now()): string {
  if (!Number.isFinite(timestamp)) return ''
  const diff = now - timestamp
  if (diff < 60_000) return '刚刚'
  if (diff < 3_600_000 && startOfLocalDay(timestamp) === startOfLocalDay(now)) {
    return `${Math.floor(diff / 60_000)} 分钟前`
  }
  if (startOfLocalDay(timestamp) === startOfLocalDay(now)) return `${Math.floor(diff / 3_600_000)} 小时前`
  const date = new Date(timestamp)
  const monthDay = `${date.getMonth() + 1} 月 ${date.getDate()} 日`
  if (startOfLocalDay(timestamp) === startOfLocalDay(now - 86_400_000)) return '昨天'
  return date.getFullYear() === new Date(now).getFullYear()
    ? monthDay
    : `${date.getFullYear()} 年 ${monthDay}`
}

/**
 * 计数 → 「1,234」；一万及以上缩成「1.2 万」（正好整数时不带小数）。
 * 例：formatCount(9876) → '9,876'；formatCount(12345) → '1.2 万'
 */
export function formatCount(value: number): string {
  if (!Number.isFinite(value)) return '—'
  if (Math.abs(value) < 10_000) return value.toLocaleString('en-US')
  const wan = value / 10_000
  return `${Number.isInteger(wan) ? wan : wan.toFixed(1)} 万`
}

/**
 * 比例 → 带符号的百分比，保留一位小数；正数带加号，0 不带符号。
 * 例：formatSignedPercent(0.125) → '+12.5%'；formatSignedPercent(-0.032) → '-3.2%'
 */
export function formatSignedPercent(ratio: number): string {
  const percent = ratio * 100
  const text = `${Math.abs(percent).toFixed(1)}%`
  if (percent === 0) return text
  return percent > 0 ? `+${text}` : `-${text}`
}
