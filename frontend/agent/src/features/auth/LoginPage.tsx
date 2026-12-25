import { useEffect, useState, type FormEvent, type KeyboardEvent, type ReactNode } from 'react'
import { useLocation, useNavigate } from 'react-router'
import { CircleAlertIcon } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { ApiError } from '@/shared/api/http'
import { useAuth } from '@/entities/user'
import { AuthBrandPanel } from './AuthBrandPanel'
import { authCopy } from './copy'

const failureMessage = (e: unknown) => (e instanceof ApiError ? e.message : authCopy.operationFailed)

const TABS = [
  ['login', authCopy.tabLogin],
  ['register', authCopy.tabRegister],
] as const

type AuthMode = (typeof TABS)[number][0]

export function LoginPage({ themeSlot }: { themeSlot?: ReactNode }) {
  const { user, login, register } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  // 登录后回到被拦下的页面
  const from = (location.state as { from?: string } | null)?.from

  const [mode, setMode] = useState<AuthMode>('login')
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  // 已登录的直接进主界面（登录成功后 user 一变就走这里）
  useEffect(() => {
    if (user) navigate(from ?? '/', { replace: true })
  }, [user, from, navigate])

  async function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setError(null)
    setSubmitting(true)
    try {
      await (mode === 'login' ? login : register)(username.trim(), password)
    } catch (e) {
      setError(failureMessage(e))
    } finally {
      setSubmitting(false)
    }
  }

  const fieldClass = 'flex flex-col gap-2'

  // 登录 / 注册是一组 tab：左右方向键切换，焦点跟着走（修 D4）
  function onTabKeyDown(event: KeyboardEvent<HTMLButtonElement>, value: AuthMode) {
    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return
    event.preventDefault()
    const next: AuthMode = value === 'login' ? 'register' : 'login'
    setMode(next)
    setError(null)
    document.getElementById(`auth-tab-${next}`)?.focus()
  }

  return (
    <div className="bg-background grid min-h-dvh lg:grid-cols-[minmax(0,1.05fr)_minmax(0,0.95fr)]">
      <AuthBrandPanel />

      <main className="relative flex min-w-0 items-center justify-center px-5 py-16 sm:px-8 lg:px-12">
        {themeSlot && (
          <div className="absolute top-5 right-5 sm:top-8 sm:right-8">{themeSlot}</div>
        )}

        <div className="w-full max-w-[26rem]">
          <div className="mb-10 text-center lg:hidden">
            <div className="font-serif text-2xl font-semibold tracking-tight">webagent</div>
          </div>

          <h1 className="font-serif mb-8 text-2xl font-semibold tracking-tight">
            {mode === 'login' ? authCopy.welcomeBack : authCopy.createAccount}
          </h1>

          <div
            role="tablist"
            aria-label={authCopy.tablistLabel}
            className="border-line mb-8 flex gap-6 border-b text-sm"
          >
            {TABS.map(([value, label]) => (
              <button
                key={value}
                id={`auth-tab-${value}`}
                role="tab"
                type="button"
                aria-selected={mode === value}
                aria-controls="auth-panel"
                tabIndex={mode === value ? 0 : -1}
                onClick={() => {
                  setMode(value)
                  setError(null)
                }}
                onKeyDown={(event) => onTabKeyDown(event, value)}
                className={
                  mode === value
                    ? 'border-foreground text-foreground relative flex-1 rounded-t-sm border-b-2 px-1 pt-1 pb-3 font-medium outline-none pointer-coarse:min-h-10 focus-visible:ring-2 focus-visible:ring-ring'
                    : 'text-muted-foreground hover:text-foreground relative flex-1 rounded-t-sm border-b-2 border-transparent px-1 pt-1 pb-3 outline-none pointer-coarse:min-h-10 focus-visible:ring-2 focus-visible:ring-ring'
                }
              >
                {label}
              </button>
            ))}
          </div>

          <form
            id="auth-panel"
            role="tabpanel"
            aria-labelledby={`auth-tab-${mode}`}
            onSubmit={onSubmit}
            className="flex flex-col gap-5"
          >
            <label className={fieldClass}>
              <span className="text-sm font-medium">{authCopy.usernameLabel}</span>
              <Input
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                placeholder={authCopy.usernamePlaceholder}
                autoComplete="username"
                required
                autoFocus
                className="h-11 rounded-lg px-3"
              />
            </label>
            <label className={fieldClass}>
              <span className="text-sm font-medium">{authCopy.passwordLabel}</span>
              <Input
                type="password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                placeholder={authCopy.passwordPlaceholder}
                autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
                required
                className="h-11 rounded-lg px-3"
              />
            </label>

            {error && (
              <p role="alert" className="text-destructive flex items-start gap-1.5 text-sm">
                <CircleAlertIcon aria-hidden className="mt-0.5 size-4 shrink-0" />
                <span className="min-w-0">{error}</span>
              </p>
            )}

            <Button type="submit" disabled={submitting} className="h-11 w-full rounded-lg">
              {submitting ? authCopy.submitting : mode === 'login' ? authCopy.submitLogin : authCopy.submitRegister}
            </Button>
          </form>
        </div>
      </main>
    </div>
  )
}
