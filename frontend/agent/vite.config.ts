import path from 'node:path'
import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: {
    // @/* → src/*，与 tsconfig 的 paths 对应（shadcn 与 assistant-ui 的组件都按 @/ 引用）
    alias: { '@': path.resolve(import.meta.dirname, 'src') },
  },
  server: {
    // 固定端口：后端 CORS 白名单默认放行 http://localhost:5173 与 http://127.0.0.1:5173，端口变了要同步改后端配置。
    // 前端直连后端（跨域），不配 proxy：开发与部署走同一条路径
    port: 5173,
    strictPort: true,
  },
  build: {
    rolldownOptions: {
      output: {
        // 第三方库按包族分包，业务代码改动不影响它们的浏览器缓存。
        // 只分组「叶子」依赖：分组会连带把多 chunk 共用的辅助模块收进去，分得越细，入口和懒加载 chunk 之间的依赖越乱。
        // 试过给 @assistant-ui / @ag-ui 分组：加 maxSize 后 Radix 的 Primitive 内部模块落进互相 import 的 chunk，
        // 生产环境入口求值时报 "Cannot set properties of undefined (setting 'dispatchDiscreteCustomEvent')"，页面空白
        // （开发模式没有 chunk 切分，看不出来）；不加 maxSize 则入口为了几个辅助函数在启动时就加载整个 AG-UI 包。
        // 这两个包体积大，留在会话线程的懒加载 chunk 里（见 App.tsx）
        codeSplitting: {
          groups: [
            {
              name: 'vendor-react',
              test: /node_modules[\\/](?:react|react-dom|scheduler|react-router)[\\/]/,
            },
            {
              name: 'vendor-markdown',
              test: /node_modules[\\/](?:react-markdown|remark-|micromark|mdast-|unist-|unified|rehype-)[\\/]/,
            },
          ],
        },
      },
    },
    // 会话线程的懒加载 chunk 包含 assistant-ui + AG-UI 客户端 + A2UI 官方渲染器（Lit 运行时），
    // 约 1.7 MB（gzip 约 470 KB），只在该路由加载；按设计约定只调这个数，不加分组
    chunkSizeWarningLimit: 2000,
  },
})
