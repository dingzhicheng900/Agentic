import type { ReactNode } from 'react'
import { CircleAlertIcon } from 'lucide-react'
import { Label } from '@/components/ui/label'
import { cn } from '@/lib/utils'

/**
 * 与 FormField 放在同一行、要对齐的是「控件」而不是「标签」的元素（例如行尾的按钮组）加这个类。
 * 它等于标签行的高度（text-sm + leading-none = 14px）加上字段内部的间距（gap-1.5 = 6px）；
 * 改 FormField 的标签字号或间距时同步改这里。
 */
export const FORM_FIELD_CONTROL_OFFSET_CLASS = 'mt-5'

/** 传给控件的无障碍属性：控件原样展开即可接好「哪个字段、是否出错、错误说明在哪」 */
export type FormFieldControlProps = {
  id: string
  'aria-invalid'?: true
  'aria-describedby'?: string
}

/**
 * 表单字段外壳：标签 + 控件 + 提示 / 错误。children 是函数，拿到 id 与 aria 属性后展开到控件上，
 * label、错误说明与控件三者的关联只在这里接一次。
 * 例：<FormField id="start" label="开始日期" error={errors.start}>{(control) => <Input type="date" {...control} />}</FormField>
 */
export function FormField({
  id,
  label,
  error,
  hint,
  children,
  className,
}: {
  id: string
  label: string
  /** 校验失败的文案；没有失败时为 null / undefined */
  error?: string | null
  /** 出错时让位给错误文案的补充说明 */
  hint?: string
  children: (control: FormFieldControlProps) => ReactNode
  className?: string
}) {
  const errorId = `${id}-error`
  const hintId = `${id}-hint`

  return (
    <div className={cn('flex min-w-0 flex-col gap-1.5', className)}>
      <Label htmlFor={id}>{label}</Label>
      {children({
        id,
        'aria-invalid': error ? true : undefined,
        'aria-describedby': error ? errorId : hint ? hintId : undefined,
      })}
      {error ? (
        <p id={errorId} className="text-destructive flex items-start gap-1.5 text-xs">
          <CircleAlertIcon aria-hidden className="mt-px size-3.5 shrink-0" />
          <span className="min-w-0">{error}</span>
        </p>
      ) : (
        hint && (
          <p id={hintId} className="text-muted-foreground text-xs">
            {hint}
          </p>
        )
      )}
    </div>
  )
}
