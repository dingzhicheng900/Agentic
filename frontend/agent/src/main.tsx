import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter } from 'react-router'
import { v4 as uuidv4 } from 'uuid'
import 'material-icons/iconfont/filled.css'
import './index.css'
import App from './App.tsx'

// 用局域网 IP 访问页面时是非安全上下文，没有 crypto.randomUUID；
// 依赖库内部生成 id 会用到它，这里补一个等价实现
if (typeof crypto !== 'undefined' && !crypto.randomUUID) {
  Object.defineProperty(crypto, 'randomUUID', {
    value: uuidv4,
    configurable: true,
    writable: true,
  })
}

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <BrowserRouter>
      <App />
    </BrowserRouter>
  </StrictMode>,
)
