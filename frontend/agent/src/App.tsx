import { AppProviders } from '@/app/AppProviders'
import { AppRouter } from '@/app/router'

/** 装配入口：Provider 组合见 app/AppProviders，路由表见 app/router */
export default function App() {
  return (
    <AppProviders>
      <AppRouter />
    </AppProviders>
  )
}
