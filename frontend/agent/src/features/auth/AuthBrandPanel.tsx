import {
  BotIcon,
  FileTextIcon,
  GitBranchIcon,
  LayoutTemplateIcon,
  MemoryStickIcon,
  NotebookPenIcon,
  type LucideIcon,
} from 'lucide-react'
import { authCopy } from './copy'

const DOSSIER_STEPS: readonly {
  label: string
  icon: LucideIcon
  branch?: boolean
  accent?: boolean
}[] = [
  { label: authCopy.readFile, icon: FileTextIcon, accent: true },
  { label: authCopy.dispatchSubtask, icon: BotIcon, branch: true },
  { label: authCopy.searchMemory, icon: MemoryStickIcon },
  { label: authCopy.generateInterface, icon: LayoutTemplateIcon },
]

/** 卷宗中的一条工作记录：竖轨串珠 + 工具动宾标签，子任务从当前项再分支 */
function DossierStep({
  label,
  icon: Icon,
  branch = false,
  accent = false,
}: {
  label: string
  icon: LucideIcon
  branch?: boolean
  accent?: boolean
}) {
  return (
    <div>
      <div className="bg-trace/60 relative flex items-center gap-2.5 rounded-lg px-3 py-2.5">
        <span
          aria-hidden
          className={`absolute top-1/2 -left-5 size-2 -translate-x-1/2 -translate-y-1/2 rounded-full ring-4 ring-raised ${
            accent ? 'bg-ochre' : 'bg-rail'
          }`}
        />
        <Icon aria-hidden className="text-muted-foreground size-3.5 shrink-0" />
        <span className="text-quote text-xs font-medium">{label}</span>
        <span aria-hidden className="bg-rail/50 ms-auto h-1 w-7 rounded-full" />
      </div>

      {branch && (
        <div className="relative ml-4 mt-2 pl-4">
          <span
            aria-hidden
            className="border-rail/70 absolute top-0 left-0 h-1/2 w-4 rounded-bl border-b border-l"
          />
          <div className="border-line bg-background/70 flex items-center gap-2 rounded-md border px-2.5 py-2">
            <GitBranchIcon aria-hidden className="text-muted-foreground size-3.5 shrink-0" />
            <span className="text-muted-foreground text-[0.65rem]">{authCopy.subtask}</span>
          </div>
        </div>
      )}
    </div>
  )
}

/** 登录页左侧品牌面板：任务纸、工作记录卷宗与结果纸组成一段可回看的执行叙事 */
export function AuthBrandPanel() {
  return (
    <section className="border-line bg-surface hidden overflow-hidden border-r lg:flex lg:flex-col lg:justify-between lg:p-10 xl:p-14">
      <div>
        <div className="flex items-start justify-between gap-4">
          <div className="font-serif text-2xl font-semibold tracking-tight">webagent</div>
          <div aria-hidden className="hidden items-center gap-1.5 xl:flex">
            <span className="border-line bg-raised/50 text-muted-foreground rounded-md border px-2 py-1 text-[0.65rem]">
              {authCopy.contextLabel}
            </span>
            <span className="border-line bg-raised/50 text-muted-foreground rounded-md border px-2 py-1 text-[0.65rem]">
              {authCopy.memoryLabel}
            </span>
            <span className="border-line bg-raised/50 text-muted-foreground rounded-md border px-2 py-1 text-[0.65rem]">
              {authCopy.historyLabel}
            </span>
          </div>
        </div>

        <div className="relative mt-8 max-w-md ps-4 sm:mt-10">
          <span aria-hidden className="bg-rail absolute inset-y-1 left-0 w-px" />
          <span aria-hidden className="bg-foreground/70 absolute top-1.5 -left-1 size-2 rounded-full" />
          <div className="text-muted-foreground mb-3 text-[0.65rem] tracking-[0.16em]">
            {authCopy.brandEyebrow}
          </div>
          <h2 className="font-serif text-foreground text-2xl leading-[1.35] font-semibold tracking-tight">
            {authCopy.brandHeadline}
            <br />
            <span className="text-quote">{authCopy.brandHeadlineEmphasis}</span>
          </h2>
          <p className="text-muted-foreground mt-3 max-w-xs text-xs leading-relaxed">
            {authCopy.brandDescription}
          </p>
        </div>
      </div>

      <div aria-hidden className="relative mx-auto mt-4 mb-2 w-full max-w-xl pb-12 select-none">
        <div className="border-rail/30 absolute inset-[7%] rounded-full border" />
        <div className="border-line bg-surface/70 absolute top-[16%] left-[6%] h-[66%] w-[86%] -rotate-6 rounded-2xl border" />
        <div className="border-line bg-raised/50 absolute top-[12%] right-[5%] h-[68%] w-[86%] rotate-5 rounded-2xl border" />

        <div className="border-line bg-background absolute -top-1 left-[8%] z-10 w-[54%] -rotate-3 rounded-xl border p-3 shadow-[var(--shadow-card)]">
          <div className="mb-2 flex items-center gap-2">
            <FileTextIcon aria-hidden className="text-muted-foreground size-3.5 shrink-0" />
            <span className="text-muted-foreground text-[0.65rem]">{authCopy.taskLabel}</span>
            <span className="text-muted-foreground/70 ms-auto font-mono text-[0.6rem]">01</span>
          </div>
          <div className="space-y-1.5">
            <div className="bg-rail/70 h-1.5 w-[88%] rounded-full" />
            <div className="bg-rail/50 h-1.5 w-[62%] rounded-full" />
          </div>
        </div>

        <span aria-hidden className="bg-rail/50 absolute top-[13%] left-[35%] z-0 h-10 w-px" />

        <div className="border-line bg-raised relative z-10 mx-auto mt-12 w-[90%] -rotate-2 rounded-2xl border p-6 shadow-[var(--shadow-card)] sm:p-7">
          <div className="border-line mb-4 flex items-center gap-2 border-b pb-3">
            <NotebookPenIcon aria-hidden className="text-muted-foreground size-4 shrink-0" />
            <span className="text-foreground text-sm font-medium">{authCopy.dossierTitle}</span>
            <span className="text-muted-foreground ms-auto font-mono text-[0.65rem] tracking-[0.12em]">
              01 / 04
            </span>
          </div>

          <div className="relative">
            <span aria-hidden className="bg-rail absolute top-2 bottom-2 left-2 w-px" />
            <div className="space-y-3 pl-5">
              {DOSSIER_STEPS.map((step) => (
                <DossierStep key={step.label} {...step} />
              ))}
            </div>
          </div>

          <div className="absolute -right-5 top-8 bottom-8 flex flex-col justify-between">
            <span aria-hidden className="bg-rail/70 h-0.5 w-2 rounded-full" />
            <span aria-hidden className="bg-muted-foreground/60 h-0.5 w-3 rounded-full" />
            <span aria-hidden className="bg-rail/70 h-0.5 w-1.5 rounded-full" />
            <span aria-hidden className="bg-rail/70 h-0.5 w-2.5 rounded-full" />
          </div>
        </div>

        <div className="border-line bg-background absolute -right-1 -bottom-1 z-20 w-[47%] rotate-3 rounded-xl border p-3 shadow-[var(--shadow-card)]">
          <div className="mb-2 flex items-center gap-2">
            <span aria-hidden className="bg-ok size-1.5 shrink-0 rounded-full" />
            <span className="text-muted-foreground text-[0.65rem]">{authCopy.resultLabel}</span>
            <span className="text-muted-foreground/70 ms-auto font-mono text-[0.6rem]">04</span>
          </div>
          <div className="space-y-1.5">
            <div className="bg-rail/70 h-1.5 w-[78%] rounded-full" />
            <div className="bg-rail/50 h-1.5 w-[52%] rounded-full" />
          </div>
        </div>
      </div>
    </section>
  )
}
