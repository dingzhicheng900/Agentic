# `src/components/` —— registry 契约区，业务只读

本目录（连同 `src/lib/utils.ts`、`src/hooks/`）是 **registry 契约区**，内容由官方 registry 生成，不是业务代码。

## 为什么不能动路径、不能顺手重构

`components.json` 的 `aliases` 写死了这些位置：

| alias | 指向 |
| --- | --- |
| `components` | `@/components` |
| `ui` | `@/components/ui` |
| `utils` | `@/lib/utils` |
| `hooks` | `@/hooks` |
| `lib` | `@/lib` |
| `css` | `@/index.css` |

registry 生成的代码内部一律按 `@/components/ui/button`、`@/lib/utils`、`@/hooks/...` 这些路径 import。一旦改名或搬位置，`npx shadcn add` / assistant-ui registry 再拉一次就会重新生成到原路径，产生两份并存的组件，或者直接拉不下来。

## 规则

1. **业务代码只 import 本目录，不 import 本目录以外的业务层再被本目录反向引用**（registry 文件不知道 `app/` `features/` `entities/` 的存在）。
2. **定制走组合，不走修改**：`Thread` 的 `components` prop（见 `assistant-ui/elements/thread.aui.tsx` 的 `ThreadComponents` 导出）是官方覆盖点，`AssistantMessage` / `Welcome` / `Indicator` / `ToolFallback` / `ToolGroup` / `ReasoningGroup` / `TaskGroup` / `ComposerExtra` 都能整体替换。自研实现放 `src/features/thread/parts/`。
3. **必须改 registry 文件时**（例如把残留英文改成中文），逐条登记到 [`assistant-ui/LOCAL_CHANGES.md`](./assistant-ui/LOCAL_CHANGES.md)，重新拉 registry 时按它对照恢复。
4. 更新组件按 registry 重新拉，不要手工同步上游改动。
5. `oxlint` 报的 `only-export-components` 警告大部分来自本目录（同文件里既导出组件又导出常量/工具函数是 registry 的写法），**不用清零**（见仓库根 `AGENTS.md`「webagent 前端」一节）。

## 目录内容

- `ui/` —— shadcn radix-nova 预设生成的基础组件（13 个文件）。2026-12-16 为管理后台补了 `card` / `table` / `checkbox` / `select` / `badge` / `label`，其中两个文件的图标 import 有本地替换，见 [`assistant-ui/LOCAL_CHANGES.md`](./assistant-ui/LOCAL_CHANGES.md) 第十节。
- `assistant-ui/elements/` —— assistant-ui 的 Radix flavor 组件（15 个文件），其中 `thread.aui.tsx`、`tool-fallback.aui.tsx` 是界面主体。
- `assistant-ui/utils/` —— registry 附带的辅助函数。
