// 构建后检查：dist 里的 chunk 之间不允许出现循环 import，有就让构建失败。
// 手工分包（vite.config.ts 的 codeSplitting.groups）分得不当时，Radix 这类内部模块会落进互相引用的两个 chunk，
// 生产环境入口的求值顺序被打乱，页面直接空白；而开发模式没有 chunk 切分，typecheck / test / lint 都发现不了。
// 只看静态 import：动态 import 的 chunk 加载时依赖早已就绪，成环也不会打乱求值顺序。
import { readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'

const dir = join(import.meta.dirname, '..', 'dist', 'assets')
const files = readdirSync(dir).filter((file) => file.endsWith('.js'))
const depsOf = (file) =>
  [...readFileSync(join(dir, file), 'utf8').matchAll(/from\s*["']\.\/([^"']+\.js)["']/g)].map((match) => match[1])

const VISITING = 1
const DONE = 2
const states = new Map()
const path = []
const cycles = new Set()

function visit(file) {
  states.set(file, VISITING)
  path.push(file)
  for (const dep of depsOf(file)) {
    if (!files.includes(dep)) continue
    if (states.get(dep) === VISITING) {
      cycles.add([...path.slice(path.indexOf(dep)), dep].join(' -> '))
    } else if (!states.has(dep)) {
      visit(dep)
    }
  }
  path.pop()
  states.set(file, DONE)
}

files.filter((file) => !states.has(file)).forEach(visit)

if (cycles.size > 0) {
  console.error('dist 里的 chunk 存在循环 import，生产环境可能白屏。检查 vite.config.ts 的 codeSplitting.groups：')
  for (const cycle of cycles) console.error(`  ${cycle}`)
  process.exit(1)
}
