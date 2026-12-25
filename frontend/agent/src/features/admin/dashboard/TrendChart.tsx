import { useState, type KeyboardEvent, type PointerEvent } from 'react'
import { ChartColumnIcon } from 'lucide-react'
import { useElementSize } from '@/shared/hooks/use-element-size'
import { formatCount } from '@/shared/lib/format'
import { StateView } from '@/shared/ui/StateView'
import { cn } from '@/lib/utils'
import { adminCopy } from '../copy'
import { DATA_DAYS } from '../model/mock-data'
import type { DayPoint } from '../model/types'
import {
  CHART_HEIGHT,
  buildChartGeometry,
  formatDayLabel,
  formatTick,
  type Scale,
} from './trend-chart-model'

const TOOLTIP_HALF_WIDTH = 76

/**
 * 对话与消息趋势：墨色柱是每天的对话数（左轴），细线是每天的消息数（右轴）。
 * 今天那一根用赭石，表示还没过完；悬浮或用左右方向键可以逐日查看。
 * SVG 对屏幕阅读器隐藏，另附一张只读得见的逐日数据表。
 */
export function TrendChart({ points, today }: { points: DayPoint[]; today: number }) {
  const { ref: containerRef, size } = useElementSize<HTMLDivElement>()
  const [hoverIndex, setHoverIndex] = useState<number | null>(null)

  const width = size?.width ?? 0
  const geometry = buildChartGeometry(points, width, CHART_HEIGHT, today)
  const band = points.length > 0 ? geometry.plot.width / points.length : 0
  const hovered = hoverIndex !== null ? points[hoverIndex] : undefined
  const yOf = (tick: number, scale: Scale) =>
    geometry.plot.y + geometry.plot.height - (tick / scale.max) * geometry.plot.height

  function onPointerMove(event: PointerEvent<SVGSVGElement>) {
    if (points.length === 0) return
    const x = event.clientX - event.currentTarget.getBoundingClientRect().left
    const index = Math.floor((x - geometry.plot.x) / band)
    setHoverIndex(Math.min(points.length - 1, Math.max(0, index)))
  }

  function onKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight' || points.length === 0) return
    event.preventDefault()
    const last = points.length - 1
    setHoverIndex((current) => {
      // 还没选中任何一天时，从今天（最后一个点）开始
      const start = current ?? last
      return event.key === 'ArrowLeft' ? Math.max(0, start - 1) : Math.min(last, start + 1)
    })
  }

  if (points.length === 0) {
    return (
      <StateView
        tone="empty"
        icon={<ChartColumnIcon />}
        title={adminCopy.trendEmpty}
        description={adminCopy.trendEmptyHint(DATA_DAYS)}
      />
    )
  }

  const hoveredBar = hoverIndex !== null ? geometry.bars[hoverIndex] : undefined
  const tooltipLeft = Math.min(
    Math.max(hoveredBar ? hoveredBar.x + hoveredBar.width / 2 : 0, TOOLTIP_HALF_WIDTH),
    Math.max(TOOLTIP_HALF_WIDTH, width - TOOLTIP_HALF_WIDTH),
  )

  return (
    <div>
      <div
        ref={containerRef}
        tabIndex={0}
        role="group"
        aria-label={adminCopy.chartLabel}
        className="relative rounded-lg outline-none focus-visible:ring-3 focus-visible:ring-ring/50"
        onKeyDown={onKeyDown}
        onBlur={() => setHoverIndex(null)}
      >
        {width > 0 && (
          <svg
            width={width}
            height={CHART_HEIGHT}
            className="block touch-none"
            aria-hidden="true"
            onPointerMove={onPointerMove}
            onPointerLeave={() => setHoverIndex(null)}
          >
            {geometry.sessionsScale.ticks.map((tick) => (
              <g key={`left-${tick}`}>
                <line
                  x1={geometry.plot.x}
                  x2={geometry.plot.x + geometry.plot.width}
                  y1={yOf(tick, geometry.sessionsScale)}
                  y2={yOf(tick, geometry.sessionsScale)}
                  className="stroke-line"
                />
                <text
                  x={geometry.plot.x - 8}
                  y={yOf(tick, geometry.sessionsScale)}
                  textAnchor="end"
                  dominantBaseline="middle"
                  className="fill-muted-foreground font-mono text-[10px]"
                >
                  {formatTick(tick)}
                </text>
              </g>
            ))}
            {geometry.messagesScale.ticks.map((tick) => (
              <text
                key={`right-${tick}`}
                x={geometry.plot.x + geometry.plot.width + 8}
                y={yOf(tick, geometry.messagesScale)}
                textAnchor="start"
                dominantBaseline="middle"
                className="fill-muted-foreground font-mono text-[10px]"
              >
                {formatTick(tick)}
              </text>
            ))}

            {hoveredBar && (
              <line
                x1={hoveredBar.x + hoveredBar.width / 2}
                x2={hoveredBar.x + hoveredBar.width / 2}
                y1={geometry.plot.y}
                y2={geometry.plot.y + geometry.plot.height}
                className="stroke-rail"
                strokeDasharray="3 3"
              />
            )}

            {geometry.bars.map((bar, index) => (
              <rect
                key={index}
                x={bar.x}
                y={bar.y}
                width={bar.width}
                height={Math.max(0, bar.height)}
                rx={2}
                className={cn(
                  bar.isToday ? 'fill-ochre' : 'fill-foreground',
                  hoverIndex === null ? 'opacity-75' : hoverIndex === index ? 'opacity-100' : 'opacity-40',
                )}
              />
            ))}

            {points.length > 1 && (
              <polyline
                points={geometry.line.map((dot) => `${dot.x},${dot.y}`).join(' ')}
                fill="none"
                strokeWidth={1.5}
                strokeLinejoin="round"
                strokeLinecap="round"
                className="stroke-muted-foreground"
              />
            )}
            {geometry.line.map((dot, index) => (
              <circle
                key={index}
                cx={dot.x}
                cy={dot.y}
                r={hoverIndex === index ? 3.5 : 2.5}
                strokeWidth={1.5}
                className={dot.isToday ? 'fill-ochre stroke-ochre' : 'fill-card stroke-muted-foreground'}
              />
            ))}

            {geometry.xLabels.map((label, index) => (
              <text
                key={`${label.text}-${index}`}
                x={label.x}
                y={geometry.plot.y + geometry.plot.height + 18}
                textAnchor="middle"
                className={cn(
                  'fill-muted-foreground font-mono text-[10px]',
                  label.isToday && 'fill-ochre-ink font-medium',
                )}
              >
                {label.text}
              </text>
            ))}
          </svg>
        )}

        {hovered && (
          <div
            role="tooltip"
            className="bg-popover text-popover-foreground pointer-events-none absolute top-2 z-10 -translate-x-1/2 rounded-lg border px-2.5 py-1.5 text-xs shadow-md"
            style={{ left: tooltipLeft }}
          >
            <p className="text-muted-foreground mb-1 font-mono">
              {formatDayLabel(hovered.day)}
              {hovered.day === today && ` · ${adminCopy.today}`}
            </p>
            <p className="flex items-center gap-1.5">
              <span aria-hidden className="bg-foreground inline-block size-2 rounded-[2px]" />
              {adminCopy.legendSessions}
              <span className="font-mono tabular-nums">{formatCount(hovered.sessions)}</span>
            </p>
            <p className="flex items-center gap-1.5">
              <span aria-hidden className="bg-muted-foreground inline-block h-0.5 w-3" />
              {adminCopy.legendMessages}
              <span className="font-mono tabular-nums">{formatCount(hovered.messages)}</span>
            </p>
          </div>
        )}
      </div>

      <div className="text-muted-foreground mt-2 flex items-center gap-4 text-xs" aria-hidden="true">
        <span className="flex items-center gap-1.5">
          <span className="bg-foreground inline-block size-2 rounded-[2px]" />
          {adminCopy.legendSessions}
        </span>
        <span className="flex items-center gap-1.5">
          <span className="bg-muted-foreground inline-block h-0.5 w-3" />
          {adminCopy.legendMessages}
        </span>
      </div>

      <table className="sr-only">
        <caption>{adminCopy.trendTitle}</caption>
        <thead>
          <tr>
            <th scope="col">{adminCopy.colDate}</th>
            <th scope="col">{adminCopy.legendSessions}</th>
            <th scope="col">{adminCopy.legendMessages}</th>
          </tr>
        </thead>
        <tbody>
          {points.map((point) => (
            <tr key={point.day}>
              <td>{formatDayLabel(point.day)}</td>
              <td>{point.sessions}</td>
              <td>{point.messages}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
