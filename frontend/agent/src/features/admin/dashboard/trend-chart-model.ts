import { adminCopy } from '../copy'
import type { DayPoint } from '../model/types'

/** 一个数轴：最大值、步长与刻度（刻度从 0 起，间隔相等） */
export type Scale = {
  max: number
  step: number
  ticks: number[]
}

/** 趋势图的固定高度与四周留白（像素）。宽度随容器变化 */
export const CHART_HEIGHT = 264
export const CHART_MARGIN = { top: 16, right: 44, bottom: 28, left: 40 } as const

/**
 * 取「好看」的刻度：步长落在 1 / 2 / 2.5 / 5 × 10^n 上，刻度数约 tickCount + 1，最大值一定盖住 maxValue。
 * 例：niceScale(57)  →  { max: 60, step: 20, ticks: [0, 20, 40, 60] }
 */
export function niceScale(maxValue: number, tickCount = 4): Scale {
  if (!(maxValue > 0)) {
    return {
      max: tickCount,
      step: 1,
      ticks: Array.from({ length: tickCount + 1 }, (_, index) => index),
    }
  }
  const rough = maxValue / tickCount
  const magnitude = 10 ** Math.floor(Math.log10(rough))
  const residual = rough / magnitude
  const factor = [1, 2, 2.5, 5, 10].find((candidate) => candidate >= residual - 1e-9) ?? 10
  const step = factor * magnitude
  const steps = Math.ceil(maxValue / step - 1e-9)
  return { max: step * steps, step, ticks: Array.from({ length: steps + 1 }, (_, index) => index * step) }
}

/** 刻度值 → 文本：整数照写，小数保留一位。例：formatTick(2.5) → '2.5' */
export function formatTick(value: number): string {
  return Number.isInteger(value) ? String(value) : value.toFixed(1)
}

/** 本地日 → 「月/日」。例：formatDayLabel(new Date(2026, 11, 16).getTime()) → '12/16' */
export function formatDayLabel(day: number): string {
  const date = new Date(day)
  return `${date.getMonth() + 1}/${date.getDate()}`
}

/**
 * 横轴标注的起点下标：每隔 stride 个标一个，并让最后一个点（今天）一定被标到。
 * 例：labelOffset(30, 4) → 1，即标注下标 1、5、9 … 29
 */
export function labelOffset(pointCount: number, stride: number): number {
  return stride > 0 && pointCount > 0 ? (pointCount - 1) % stride : 0
}

export type ChartGeometry = {
  /** 绘图区（不含坐标轴文字） */
  plot: { x: number; y: number; width: number; height: number }
  /** 左轴：对话数 */
  sessionsScale: Scale
  /** 右轴：消息数 */
  messagesScale: Scale
  bars: { x: number; y: number; width: number; height: number; isToday: boolean }[]
  line: { x: number; y: number; isToday: boolean }[]
  xLabels: { x: number; text: string; isToday: boolean }[]
}

/**
 * 把逐日数据换算成 SVG 坐标：每个点占等宽的一格，柱画在格子中间，折线穿过格子中心。
 * today 是「今天」的 00:00，用来把今天那一根标成进行中。
 */
export function buildChartGeometry(
  points: readonly DayPoint[],
  width: number,
  height: number,
  today: number,
  maxLabels = 8,
): ChartGeometry {
  const plot = {
    x: CHART_MARGIN.left,
    y: CHART_MARGIN.top,
    width: Math.max(0, width - CHART_MARGIN.left - CHART_MARGIN.right),
    height: Math.max(0, height - CHART_MARGIN.top - CHART_MARGIN.bottom),
  }
  const sessionsScale = niceScale(points.reduce((max, point) => Math.max(max, point.sessions), 0))
  const messagesScale = niceScale(points.reduce((max, point) => Math.max(max, point.messages), 0))
  const band = points.length > 0 ? plot.width / points.length : 0
  const barWidth = Math.max(2, Math.min(band * 0.55, 28))
  const centerOf = (index: number) => plot.x + band * (index + 0.5)
  const heightOf = (value: number, scale: Scale) => (value / scale.max) * plot.height

  const stride = Math.max(1, Math.ceil(points.length / maxLabels))
  const offset = labelOffset(points.length, stride)

  return {
    plot,
    sessionsScale,
    messagesScale,
    bars: points.map((point, index) => {
      const barHeight = heightOf(point.sessions, sessionsScale)
      return {
        x: centerOf(index) - barWidth / 2,
        y: plot.y + plot.height - barHeight,
        width: barWidth,
        height: barHeight,
        isToday: point.day === today,
      }
    }),
    line: points.map((point, index) => ({
      x: centerOf(index),
      y: plot.y + plot.height - heightOf(point.messages, messagesScale),
      isToday: point.day === today,
    })),
    xLabels: points
      .map((point, index) => ({
        x: centerOf(index),
        text: point.day === today ? adminCopy.today : formatDayLabel(point.day),
        isToday: point.day === today,
      }))
      .filter((_, index) => (index - offset) % stride === 0),
  }
}
