import { useState, type FormEvent } from 'react'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { cn } from '@/lib/utils'
import { FORM_FIELD_CONTROL_OFFSET_CLASS, FormField } from '@/shared/ui/FormField'
import { startOfLocalDay } from '@/shared/lib/format'
import { adminCopy } from '../copy'
import {
  CUSTOM_RANGE_LIMIT_DAYS,
  addDays,
  hasErrors,
  toRange,
  toDateInput,
  validateCustomRange,
  type CustomRangeErrors,
} from '../model/range'
import type { DateRange } from '../model/types'

type Draft = { start: string; end: string }

/**
 * 自定义起止日期：提交时全量校验；显示过错误之后，每改一下就重新校验，改对的字段即时清掉错误。
 * 「清除」把表单恢复成默认的近 7 天，并通知页面退出自定义模式。
 */
export function CustomRangeForm({
  draft,
  onApply,
  onClear,
}: {
  draft: Draft
  onApply: (range: DateRange) => void
  onClear: () => void
}) {
  const [start, setStart] = useState(draft.start)
  const [end, setEnd] = useState(draft.end)
  const [errors, setErrors] = useState<CustomRangeErrors | null>(null)

  // 日期输入框的上下限与「清除」后的默认值（近 7 天）；组件存活期间只算一次
  const [bounds] = useState(() => {
    const today = startOfLocalDay(Date.now())
    return {
      min: toDateInput(addDays(today, -(CUSTOM_RANGE_LIMIT_DAYS - 1))),
      max: toDateInput(today),
      defaultStart: toDateInput(addDays(today, -6)),
    }
  })

  function update(patch: Partial<Draft>) {
    const next = { start, end, ...patch }
    setStart(next.start)
    setEnd(next.end)
    if (errors) setErrors(validateCustomRange(next))
  }

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const nextErrors = validateCustomRange({ start, end })
    setErrors(nextErrors)
    if (hasErrors(nextErrors)) return
    const range = toRange({ start, end })
    if (range) onApply(range)
  }

  function onReset() {
    setStart(bounds.defaultStart)
    setEnd(bounds.max)
    setErrors(null)
    onClear()
  }

  return (
    <Card size="sm">
      <CardContent>
        {/* noValidate：原生校验气泡与行内错误二选一，这里统一用行内错误 */}
        <form
          onSubmit={onSubmit}
          noValidate
          aria-label={adminCopy.customRangeTitle}
          className="flex flex-wrap items-start gap-x-4 gap-y-3"
        >
          <FormField id="custom-range-start" label={adminCopy.customStart} error={errors?.start ?? null} className="w-40">
            {(control) => (
              <Input
                type="date"
                min={bounds.min}
                max={bounds.max}
                value={start}
                onChange={(event) => update({ start: event.target.value })}
                {...control}
              />
            )}
          </FormField>
          <FormField id="custom-range-end" label={adminCopy.customEnd} error={errors?.end ?? null} className="w-40">
            {(control) => (
              <Input
                type="date"
                min={bounds.min}
                max={bounds.max}
                value={end}
                onChange={(event) => update({ end: event.target.value })}
                {...control}
              />
            )}
          </FormField>
          {/* 下移一个标签行的高度，让按钮与日期输入框对齐；字段下面出现错误文字时按钮也不跳动 */}
          <div
            className={cn(
              'flex h-8 items-center gap-2 pointer-coarse:h-10',
              FORM_FIELD_CONTROL_OFFSET_CLASS,
            )}
          >
            <Button type="submit" size="sm" className="pointer-coarse:min-h-10">
              {adminCopy.customApply}
            </Button>
            <Button
              type="button"
              variant="outline"
              size="sm"
              className="pointer-coarse:min-h-10"
              onClick={onReset}
            >
              {adminCopy.customReset}
            </Button>
          </div>
        </form>
      </CardContent>
    </Card>
  )
}
