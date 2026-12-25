import { useEffect, useRef, useState, type KeyboardEvent } from 'react'
import { InboxIcon, SearchIcon, Trash2Icon } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { Input } from '@/components/ui/input'
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import { Skeleton } from '@/components/ui/skeleton'
import { Table, TableBody, TableCell, TableCaption, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { Tooltip, TooltipContent, TooltipProvider, TooltipTrigger } from '@/components/ui/tooltip'
import { TooltipIconButton } from '@/components/assistant-ui/elements/tooltip-icon-button'
import { cn } from '@/lib/utils'
import { useAsyncResource } from '@/shared/hooks/use-async-resource'
import { formatCount, formatRelativeTime } from '@/shared/lib/format'
import { ConfirmDialog } from '@/shared/ui/ConfirmDialog'
import { Pagination } from '@/shared/ui/Pagination'
import { StateView } from '@/shared/ui/StateView'
import { pushToast } from '@/shared/ui/toast-store'
import { adminCopy } from '../copy'
import { adminApi } from '../model/mock-api'
import { clampPage, isSessionStatusFilter, totalPages } from '../model/session-query'
import type { AdminSession, SessionStatusFilter } from '../model/types'
import { DashboardPanel } from './DashboardPanel'

const PAGE_SIZE = 8
const SEARCH_DEBOUNCE_MS = 300
const NO_SELECTION: ReadonlySet<string> = new Set()
/** 表头文字：小一号、字距略开，与会话列表的「今天 / 本周」分组标题同一语言 */
const HEAD_CLASS = 'text-muted-foreground h-9 text-xs font-normal tracking-[0.04em]'

const STATUS_LABELS: Record<SessionStatusFilter, string> = {
  all: adminCopy.statusAll,
  running: adminCopy.statusRunning,
  completed: adminCopy.statusCompleted,
}

/** 一批待删除的会话：title 只在单条删除时有，用来在确认框里点名 */
type DeleteTarget = { ids: string[]; title?: string }

/**
 * 最近会话：搜索（防抖 300ms，回车立即、Esc 清空）+ 状态筛选 + 分页 + 多选批量删除。
 * 选择只在当前页内有效，翻页或改筛选就清空；进行中的会话不能选也不能删。
 */
export function RecentSessions() {
  const [keyword, setKeyword] = useState('')
  // 真正拿去查询的关键词：输入停顿或回车后才更新
  const [committed, setCommitted] = useState('')
  const [status, setStatus] = useState<SessionStatusFilter>('all')
  const [page, setPage] = useState(1)
  const [selected, setSelected] = useState<ReadonlySet<string>>(NO_SELECTION)
  // 待删除的目标只更新不清空：对话框的关闭动画期间，标题与说明要靠它保持原样，否则会闪成「批量删除」
  const [deleteTarget, setDeleteTarget] = useState<DeleteTarget | null>(null)
  const [deleteOpen, setDeleteOpen] = useState(false)
  const [deleting, setDeleting] = useState(false)
  const [deleteError, setDeleteError] = useState<string | null>(null)
  const debounce = useRef<number | undefined>(undefined)

  const resource = useAsyncResource(
    () => adminApi.sessions.list({ keyword: committed, status, page, pageSize: PAGE_SIZE }),
    [committed, status, page],
  )
  const result = resource.data

  useEffect(() => () => window.clearTimeout(debounce.current), [])

  function commitKeyword(next: string) {
    setCommitted(next.trim())
    setPage(1)
    setSelected(NO_SELECTION)
  }

  function onKeywordChange(next: string) {
    setKeyword(next)
    window.clearTimeout(debounce.current)
    debounce.current = window.setTimeout(() => commitKeyword(next), SEARCH_DEBOUNCE_MS)
  }

  function onKeywordKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === 'Enter') {
      event.preventDefault()
      window.clearTimeout(debounce.current)
      commitKeyword(keyword)
    } else if (event.key === 'Escape' && keyword) {
      window.clearTimeout(debounce.current)
      setKeyword('')
      commitKeyword('')
    }
  }

  function onStatusChange(next: SessionStatusFilter) {
    setStatus(next)
    setPage(1)
    setSelected(NO_SELECTION)
  }

  function onPageChange(next: number) {
    setPage(next)
    setSelected(NO_SELECTION)
  }

  function clearFilters() {
    window.clearTimeout(debounce.current)
    setKeyword('')
    setCommitted('')
    onStatusChange('all')
  }

  function toggleRow(id: string, checked: boolean) {
    setSelected((current) => {
      const next = new Set(current)
      if (checked) next.add(id)
      else next.delete(id)
      return next
    })
  }

  function togglePage(checked: boolean) {
    setSelected(checked ? new Set(deletable.map((session) => session.id)) : NO_SELECTION)
  }

  function askDelete(session: AdminSession) {
    setDeleteError(null)
    setDeleteTarget({ ids: [session.id], title: session.title })
    setDeleteOpen(true)
  }

  function askBatchDelete() {
    if (selectedCount === 0) return
    setDeleteError(null)
    setDeleteTarget({ ids: selectedIds })
    setDeleteOpen(true)
  }

  async function onDelete() {
    if (!deleteTarget) return
    const count = deleteTarget.ids.length
    setDeleting(true)
    setDeleteError(null)
    try {
      await adminApi.sessions.remove(deleteTarget.ids)
      setDeleteOpen(false)
      setSelected(NO_SELECTION)
      pushToast(adminCopy.deleteDone(count), 'success')
      // 把当前页删空了（比如最后一页整页删掉）：页码退到最后一个还有数据的页，deps 一变自然重新请求
      const nextPage = clampPage(page, (result?.total ?? count) - count, PAGE_SIZE)
      if (nextPage !== page) setPage(nextPage)
      else resource.reload()
    } catch (e) {
      setDeleteError(e instanceof Error ? e.message : adminCopy.deleteFailed)
    } finally {
      setDeleting(false)
    }
  }

  const items = result?.items ?? []
  const deletable = items.filter((session) => session.status !== 'running')
  const selectedIds = deletable.filter((session) => selected.has(session.id)).map((session) => session.id)
  const selectedCount = selectedIds.length
  const pageChecked =
    deletable.length > 0 && selectedCount === deletable.length ? true : selectedCount > 0 ? 'indeterminate' : false
  const filtered = committed !== '' || status !== 'all'

  const toolbar = (
    <div className="flex flex-wrap items-center gap-2">
      <div className="relative min-w-0 flex-1 sm:max-w-64">
        <SearchIcon
          aria-hidden
          className="text-muted-foreground pointer-events-none absolute top-1/2 start-2.5 size-4 -translate-y-1/2"
        />
        <Input
          type="search"
          value={keyword}
          onChange={(event) => onKeywordChange(event.target.value)}
          onKeyDown={onKeywordKeyDown}
          placeholder={adminCopy.searchPlaceholder}
          aria-label={adminCopy.searchLabel}
          className="h-8 ps-8 text-sm pointer-coarse:h-10"
        />
      </div>
      <Select
        value={status}
        onValueChange={(value) => {
          if (isSessionStatusFilter(value)) onStatusChange(value)
        }}
      >
        <SelectTrigger className="w-28 pointer-coarse:min-h-10" aria-label={adminCopy.statusFilterLabel}>
          <SelectValue />
        </SelectTrigger>
        <SelectContent>
          {(Object.keys(STATUS_LABELS) as SessionStatusFilter[]).map((value) => (
            <SelectItem key={value} value={value}>
              {STATUS_LABELS[value]}
            </SelectItem>
          ))}
        </SelectContent>
      </Select>
      {selectedCount > 0 && (
        <>
          <span aria-live="polite" className="text-sm tabular-nums">
            {adminCopy.selectedCount(selectedCount)}
          </span>
          <Button variant="destructive" size="sm" onClick={askBatchDelete}>
            <Trash2Icon aria-hidden />
            {adminCopy.batchDelete(selectedCount)}
          </Button>
          <Button variant="ghost" size="sm" onClick={() => setSelected(NO_SELECTION)}>
            {adminCopy.clearSelection}
          </Button>
        </>
      )}
    </div>
  )

  let body
  if (!result) {
    body = <TableSkeleton rows={PAGE_SIZE} />
  } else if (result.items.length === 0) {
    const emptyTitle = committed ? adminCopy.emptySearch(committed) : adminCopy.emptyStatus(STATUS_LABELS[status])
    body = (
      <TableRow className="hover:bg-transparent">
        <TableCell colSpan={8} className="whitespace-normal">
          <StateView
            tone="empty"
            icon={<InboxIcon />}
            title={filtered ? emptyTitle : adminCopy.emptySessions}
            description={filtered ? adminCopy.emptyFilterHint : adminCopy.emptySessionsHint}
            action={
              filtered ? (
                <Button variant="outline" size="sm" onClick={clearFilters}>
                  {adminCopy.clearFilters}
                </Button>
              ) : undefined
            }
          />
        </TableCell>
      </TableRow>
    )
  } else {
    body = result.items.map((session) => {
      const running = session.status === 'running'
      const isSelected = selected.has(session.id)
      return (
        <TableRow key={session.id} data-state={isSelected ? 'selected' : undefined}>
          <TableCell>
            {running ? (
              <TooltipProvider delayDuration={0}>
                <Tooltip>
                  <TooltipTrigger asChild>
                    <span className="inline-flex cursor-not-allowed" tabIndex={0}>
                      <Checkbox
                        checked={false}
                        disabled
                        aria-label={adminCopy.selectRow(session.title)}
                        className="pointer-events-none"
                      />
                    </span>
                  </TooltipTrigger>
                  <TooltipContent side="top">{adminCopy.runningProtected}</TooltipContent>
                </Tooltip>
              </TooltipProvider>
            ) : (
              <Checkbox
                checked={isSelected}
                onCheckedChange={(checked) => toggleRow(session.id, checked === true)}
                aria-label={adminCopy.selectRow(session.title)}
              />
            )}
          </TableCell>
          <TableCell className="max-w-72 truncate font-medium" title={session.title}>
            {session.title}
          </TableCell>
          <TableCell className="text-muted-foreground">{session.username}</TableCell>
          <TableCell>
            <span className="inline-flex items-center gap-1.5 text-sm">
              <span
                aria-hidden="true"
                className={cn('size-1.5 rounded-full', running ? 'bg-ochre' : 'bg-ok')}
              />
              {STATUS_LABELS[session.status]}
            </span>
          </TableCell>
          <TableCell className="text-right font-mono text-xs tabular-nums">
            {formatCount(session.messageCount)}
          </TableCell>
          <TableCell className="text-right font-mono text-xs tabular-nums">
            {formatCount(session.toolCallCount)}
          </TableCell>
          <TableCell
            className="text-muted-foreground tabular-nums"
            title={new Date(session.lastActiveAt).toLocaleString('zh-CN')}
          >
            {formatRelativeTime(session.lastActiveAt)}
          </TableCell>
          <TableCell>
            <TooltipIconButton
              tooltip={adminCopy.deleteRow(session.title)}
              side="top"
              aria-label={adminCopy.deleteRow(session.title)}
              disabled={running}
              onClick={() => askDelete(session)}
            >
              <Trash2Icon aria-hidden />
            </TooltipIconButton>
          </TableCell>
        </TableRow>
      )
    })
  }

  return (
    <>
      <DashboardPanel
        title={adminCopy.sessionsTitle}
        description={adminCopy.sessionsDescription}
        toolbar={toolbar}
        footer={
          result && (
            <Pagination
              page={result.page}
              totalPages={totalPages(result.total, PAGE_SIZE)}
              total={result.total}
              pageSize={PAGE_SIZE}
              onPageChange={onPageChange}
            />
          )
        }
        loading={resource.loading}
        error={resource.error}
        hasData={result !== null}
        onRetry={resource.reload}
        skeleton={<TableSkeleton rows={PAGE_SIZE} />}
      >
        <Table>
          <TableCaption className="sr-only">{adminCopy.sessionsTitle}</TableCaption>
          <TableHeader>
            <TableRow className="hover:bg-transparent">
              <TableHead className="w-10">
                <Checkbox
                  checked={pageChecked}
                  onCheckedChange={(checked) => togglePage(checked === true)}
                  disabled={deletable.length === 0}
                  aria-label={adminCopy.selectPage}
                />
              </TableHead>
              <TableHead className={HEAD_CLASS}>{adminCopy.colTitle}</TableHead>
              <TableHead className={HEAD_CLASS}>{adminCopy.colUser}</TableHead>
              <TableHead className={HEAD_CLASS}>{adminCopy.colStatus}</TableHead>
              <TableHead className={cn(HEAD_CLASS, 'text-right')}>{adminCopy.colMessages}</TableHead>
              <TableHead className={cn(HEAD_CLASS, 'text-right')}>{adminCopy.colToolCalls}</TableHead>
              <TableHead className={HEAD_CLASS}>{adminCopy.colLastActive}</TableHead>
              <TableHead className={cn(HEAD_CLASS, 'w-12 text-right')}>
                <span className="sr-only">{adminCopy.colActions}</span>
              </TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>{body}</TableBody>
        </Table>
      </DashboardPanel>

      <ConfirmDialog
        open={deleteOpen}
        onOpenChange={(open) => {
          setDeleteError(null)
          setDeleteOpen(open)
        }}
        tone="destructive"
        busy={deleting}
        error={deleteError}
        title={deleteTarget?.title === undefined ? adminCopy.deleteManyTitle : adminCopy.deleteOneTitle}
        description={
          deleteTarget
            ? deleteTarget.title === undefined
              ? adminCopy.deleteManyDescription(deleteTarget.ids.length)
              : adminCopy.deleteOneDescription(deleteTarget.title)
            : ''
        }
        confirmLabel={adminCopy.confirmDelete}
        onConfirm={() => void onDelete()}
      />
    </>
  )
}

function TableSkeleton({ rows }: { rows: number }) {
  return (
    <div aria-hidden="true" className="flex flex-col gap-4">
      {Array.from({ length: rows }, (_, index) => (
        <Skeleton key={index} className="h-7 w-full rounded motion-reduce:animate-none" />
      ))}
    </div>
  )
}
