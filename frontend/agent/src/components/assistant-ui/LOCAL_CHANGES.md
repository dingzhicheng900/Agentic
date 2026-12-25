# `components/assistant-ui/` 本地改动登记

registry 组件按 `npx shadcn add` / assistant-ui registry 重新拉取会**整体覆盖**本目录文件。
下面是当前工作区相对上游生成内容的本地改动，重新拉取后**逐条对照恢复**。

> 行号是 2026-12-09 的快照，仅供定位用；重新拉取后行号必然漂移，靠**上下文文本**搜索恢复，不要按行号改。
> 上游来源：`components.json` 的 `registries["@assistant-ui"] = https://r.assistant-ui.com/{name}.json`。

## 一、界面文案中文化

约定：界面文案一律简体中文（仓库根 `AGENTS.md`「webagent 前端」一节）。

| 文件 | 位置线索 | 上游原文 | 现文 |
| --- | --- | --- | --- |
| `elements/thread.aui.tsx` | 骨架屏 `sr-only` | *Loading…* | `正在加载会话` |
| `elements/thread.aui.tsx` | 历史加载按钮 / 提示 | *Load earlier messages* | `加载更早的消息` / `正在加载更早的消息` |
| `elements/thread.aui.tsx` | 空态标题 | *How can I help?* 一类 | `有什么可以帮你？` |
| `elements/thread.aui.tsx` | 输入框 placeholder / `aria-label` | *Message input…* | `输入消息，回车发送` / `消息输入框` |
| `elements/thread.aui.tsx` | 滚动到底部、复制、说话人、语音、继续/重新生成/导出等 tooltip 与 `aria-label` | 英文 | `回到底部`、`复制`、`你说：`/`助手说：`、`语音对话`、`继续`、`重新生成`、`导出 Markdown`、`有帮助`/`没帮助`、`编辑`/`取消`/`更新` 等 |
| `elements/reasoning.tsx` | `label` 默认值与耗时拼接 | *Thought* / `Xs` | `思考过程`、`（${duration} 秒）` |
| `elements/tool-group.aui.tsx` | `label` 默认值 | *X tool calls* | `${count} 次工具调用` |
| `elements/tool-fallback.aui.tsx` | 工具状态文案 | 英文 | `正在调用工具`、`等待工具结果`、`已调用工具`、`已取消`、`调用失败`、`取消原因：`/`错误：` |
| `elements/tool-fallback.aui.tsx` | 审批结果常量与按钮 | 英文 | `用户已批准`、`用户拒绝了工具执行`、`允许`/`总是允许`/`拒绝`/`总是拒绝`、`未做决定即取消`/`未做决定即过期`、`（自动）`、`已回答`/`已允许`/`已忽略`/`已拒绝` |
| `elements/tool-fallback.aui.tsx` | 提问/备注输入区 | 英文 | `输入你的回答`、`或输入你的回答`、`发送`、`忽略`、`备注`、`为你的决定添加说明`、`确认`、`返回` |
| `elements/attachment.aui.tsx` | 附件按钮 tooltip / `aria-label` | *Add attachment* | `添加附件` |
| `elements/markdown-text.tsx` | 代码块复制按钮 tooltip | *Copy* | `复制` |
| `../ui/dialog.tsx` | 关闭按钮 `sr-only`、demo 里的按钮 | *Close* | `关闭` |

## 二、尚未中文化的残留（**已知问题，不要当成上游正确**）

| 文件 | 位置线索 | 现文（英文） | 处理建议 |
| --- | --- | --- | --- |
| `elements/tool-fallback.aui.tsx` | `ToolFallbackResult` 的结果区标题 | `Result:` | 阶段 3 用 `components.ToolFallback` 整体换成自研 `ToolCallRow`（含中文标题），**不改本文件** |
| `elements/tool-fallback.aui.tsx` | 队列态提示三元分支 | `"Reply queued, not sent yet"` | 同上 |

## 三、结构/逻辑类改动

| 文件 | 位置线索 | 改动 | 原因 |
| --- | --- | --- | --- |
| `elements/thread.aui.tsx` | `ThreadView` 根节点的 style | ~~覆写 `--thread-max-width: 44rem`、`--composer-radius: 1rem`（上游默认值不同）~~ **2026-12-10 已移除整段内联 style**，四个变量（`--thread-max-width` / `--composer-bg` / `--composer-radius` / `--composer-padding`）改由 `src/app/theme/tokens.css` 统一供给 | 收束正文行宽、统一圆角。阶段 4 令牌化时移到 `src/app/theme/tokens.css` 统一供给（见第七节） |
| `elements/thread.aui.tsx` | Composer 附件按钮处 | 新增中文注释 + 条件：runtime 未配 `attachments` 适配器时不渲染「添加附件」按钮 | 本项目后端与 AgentScope 都不支持附件（方案 §8-N6） |
| `elements/thread.aui.tsx` | `ThreadView` 的 `ViewportFooter` 里 `<ThreadFollowupSuggestions />`（第 9 行 import 一并删） | **删除**「后续追问条」的渲染；`elements/follow-up-suggestions.aui.tsx` 文件本身不动（恢复为第五节说的死代码） | ❌ `ThreadComponents` 没有 suggestions 插槽。registry 追问条的显示条件是「**有消息**且未运行」，而本项目 runtime 配的 suggestions 是**空线程示例**（由 `isNewChatView` 把关的 `ThreadSuggestions` 管），不删的话发完第一条消息后同一组示例会以追问条形式再冒出来（2026-12-10 用户报告的 bug） |

## 四、重新拉取 registry 的操作顺序

1. 按 registry 重新拉，覆盖本目录。
2. 打开本文件，逐条恢复第一节、第三节与第六至八节的改动；第二节的两处英文**不用恢复**（自研 `ToolCallRow` 接管后自然消失）。
3. 跑 `npm run typecheck && npm test && npm run lint && npm run build` 四项。
4. 本文件的行号线索失效，按上下文文本重新搜索并更新行号。

## 五、备注

- `elements/reasoning.aui.tsx` 是**装配层**，`elements/reasoning.tsx` 是被它 `import { ... } from "./reasoning"` 的实现层（`ReasoningRoot` / `ReasoningTrigger` / `label` 默认值都在 `.tsx` 里）。中文化改在 `reasoning.tsx` 才生效；`reasoning.aui.tsx` 只加了一层滚动锁定。
- `elements/tool-fallback.aui.tsx`、`elements/tool-group.aui.tsx` 被 `thread.aui.tsx` 直接引用，是会话线程实际渲染工具调用与思考分组的文件。
- `elements/surfaces.tsx`、`elements/media-player.tsx`、`elements/follow-up-suggestions.aui.tsx`、`elements/attachment-state.ts` 当前**无人引用**（registry 一起拉下来的），属第一节说的「死代码刻意保留」范围，别去删。
- 本目录文件的 `only-export-components` lint 警告来自 registry 写法，**不用清零**。
- 死代码（附件 / 图片 / 音视频 / 语音 / 分支 / 反馈 / 后续建议等未配适配器的 UI）**刻意保留**：为省体积手改 registry 不划算，见设计方案 §6.5 选项 A、§8-N11。

## 六、2026-12-10 交互重设计（阶段 2-3）新增的本地改动

| 文件 | 位置线索 | 改动 | 能否用 `components` prop 替代 |
| --- | --- | --- | --- |
| `elements/thread.aui.tsx` | `AssistantActionBar` 里的 `ActionBarPrimitive.Reload` | **删除**「重新生成」按钮（`RefreshCwIcon` 的 import 一并删掉） | ❌ `ThreadComponents` 没有助手消息操作条插槽；整体替换 `AssistantMessage` 等于 fork registry |
| `elements/thread.aui.tsx` | `UserActionBar` 里的 `ActionBarPrimitive.Edit` | **删除**「编辑」按钮（`PencilIcon` 的 import 一并删掉，`UserActionBar` 只剩空的 Root） | ❌ 没有 `UserMessage` 插槽 |
| `elements/thread.aui.tsx` | `MessageError` 里的 `ActionBarPrimitive.RefreshRun` | **删除**错误条里的「重新生成」，保留 `Resume`「继续」 | ❌ 同上 |
| `elements/thread.aui.tsx` | `AssistantMessage` 的 `<MessagePrimitive.GroupedParts groupBy={groupBy}>` | 加 `indicator="always"` | ❌ 默认 `"no-text"` 在正文流式阶段不渲染 indicator 插槽，自研状态文字「正在生成…」就出不来 |

原因：上下文由服务端 AgentScope 记忆、前端只发本轮新增消息，「重新生成」与「编辑历史消息」会让 UI 与服务端上下文不一致（设计方案 §5.8 选项 A，用户已拍板禁用）。
自研的过程展示（工作记录时间轴、工具行中文化、生成中状态文字）全部走 `Thread` 的 `components` prop，见 `src/features/thread/parts/thread-components.ts`，**不需要改本目录文件**。

## 七、2026-12-10 视觉重塑（阶段 4）新增的本地改动

| 文件 | 位置线索 | 改动 | 能否用 `components` prop 替代 |
| --- | --- | --- | --- |
| `elements/thread.aui.tsx` | `ThreadRoot` 的 `<ThreadPrimitive.Root>` | **删除整段内联 `style`**（`--thread-max-width` / `--composer-bg` / `--composer-radius` / `--composer-padding` 四个变量），改由 `src/app/theme/tokens.css` 的 `:root` 供给 | ❌ 没有线程根节点的插槽；内联 style 优先级高于令牌，不删就永远盖住令牌 |

原因：阶段 4 把颜色 / 字体 / 圆角做成单一来源的设计令牌，线程几何变量一并收拢（设计方案 §6.9 阶段 4）。
删掉内联 style 后这些变量**必须**在 `tokens.css` 里存在，否则 `max-w-(--thread-max-width)`、`rounded-(--composer-radius)` 等工具类会失效（上游 CSS 里没有它们的定义）。
本目录其余文件的视觉变化（用户消息引文块、过程区竖轨、正文 15px / 行高 1.75、标题宋体、代码块等宽、发送按钮赭石）全部写在 `src/app/theme/paper.css`，按类名 / `data-slot` 覆盖，**没有改任何 registry 文件**。

## 八、2026-12-11 过程区两级折叠新增的本地改动

| 文件 | 位置线索 | 改动 | 能否用 `components` prop 替代 |
| --- | --- | --- | --- |
| `elements/thread.aui.tsx` | `ThreadComponents` 类型 + `AssistantMessage` 里 `useContext(ThreadComponentsContext)` 的解构 + `case "group-chainOfThought"` 分支 | **新增 `ChainOfThought` 可选插槽**：类型加字段、解构、分支改为「有插槽则整组交给 `<ChainOfThought group={part}>{children}</ChainOfThought>`，否则渲染原来的 `<div data-slot="aui_chain-of-thought">{children}</div>`」，默认 DOM 不变 | ❌ 上游没有 chain-of-thought 组的插槽。外层「工作记录」要包住整段子树做默认折叠，`ToolGroup` / `ReasoningGroup` 是两个同级插槽，拼不出外层容器 |

原因：非正文过程（思考 + 工具调用）默认**整段收起**成「工作记录」一行，展开后里面是思考/工具具体项、各自再点开合（2026-12-11 用户拍板，取代早前「生成中默认展开、跑完 400ms 自动折叠」的设计）。
第六节末尾「自研的过程展示不需要改本目录文件」的说法自本节起不再成立；恢复本节后，`src/features/thread/parts/` 下的 `ProcessBlock`（外层）经 `thread-components.ts` 的 `ChainOfThought: ProcessBlock` 生效，`RunTimeline.tsx` 的 `RunTimelineNestedScope` 负责给内层思考/工具项注入嵌套样式。

## 九、2026-12-14 用户操作消息（A2UI 卡片动作）新增的本地改动

| 文件 | 位置线索 | 改动 | 能否用 `components` prop 替代 |
| --- | --- | --- | --- |
| `elements/thread.aui.tsx` | `ThreadComponents` 类型 + `ThreadMessage` 的解构与 user 分支 | **新增 `UserActionMessage` 可选插槽**：类型加字段；`ThreadMessage` 读 `s.message.metadata.custom?.["kind"]`，user 消息且 `kind === "user_action"` 时渲染插槽（未提供则回退普通 `UserMessage`） | ❌ 上游没有用户消息的分派插槽，也没有「按消息类型换渲染」的口子 |

原因：A2UI 卡片提交的动作落库为用户操作消息（`messages.kind=user_action`），显示为**系统操作条**（非用户气泡，用户拍板）。实时经 `thread.append` 的 `metadata.custom.kind`、回放经 `replay-messages.ts` 附着同一个标记，线程按它分派插槽；自研实现在 `src/features/thread/parts/UserActionMessage.tsx`，经 `thread-components.ts` 的 `UserActionMessage: UserActionMessage` 生效。kind 字面量与后端 `Message.KIND_USER_ACTION` 镜像（`entities/message/types.ts`），registry 内不 import 项目模块，按字面量比较。

## 十、2026-12-16 管理后台新增的 `ui/` 组件（`card` / `table` / `checkbox` / `select` / `badge` / `label`）

来源：`https://ui.shadcn.com/r/styles/radix-nova/<name>.json`，与原有 7 个组件同一预设。**没有用 `npx shadcn add`**（不让 CLI 改 `package.json`），而是取 registry JSON 里的内容原样写入，只做了下表这一类替换。这 6 个组件的依赖只有 `cn`、`radix-ui`、`lucide-react`，都已在项目里。

| 文件 | 位置线索 | 改动 | 原因 |
| --- | --- | --- | --- |
| `ui/select.tsx` | 文件头 import 与 4 处图标 | `import { IconPlaceholder } from "@/app/(create)/components/icon-placeholder"` → `import { ChevronDownIcon, CheckIcon, ChevronUpIcon } from "lucide-react"`；`<IconPlaceholder lucide="X" … />` → `<X />`（原有的 `className` 原样保留） | 新版 registry 把图标收进项目内的占位模块，本项目没有这个模块；原有 7 个组件都是直接 import lucide，保持一致 |
| `ui/checkbox.tsx` | 文件头 import 与 1 处图标 | 同上，换成 `CheckIcon` | 同上 |

重新拉取后按上表恢复，再跑四项检查。

备注：`select.tsx` 里的 `cn-menu-target` / `cn-menu-translucent`、`card.tsx` 与 `dialog.tsx` 里的 `cn-font-heading`，在本项目没有对应的工具类，是无效类名，无害，不用处理（标题的宋体由使用方显式加 `font-serif`）。
