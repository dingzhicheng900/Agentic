# AgentScope Java v2.0.5 — A2UI 官方示例与接入说明

> **状态（2026-12-28）：已作为架构参考完成对照实施。** 本项目线协议锁定 **A2UI 1.0**，
> 与本文描述的 v0.9 示例形态（三消息分立、`agentscope.io:workbench` 目录） **不互通**；
> 示例的 composer / 确定性兜底 / 能力握手只作模式参考，代码不作兼容目标。
> 契约边界见 `../../backend/agent/webagent/src/main/resources/a2ui/_来源与说明.md`。

> 调研对象：<https://github.com/agentscope-ai/agentscope-java/tree/v2.0.5>（tag `v2.0.5`，commit `5df96ea7262e9d2e50953cdb1ac01061ff6e6002`）
> 本文只描述该 tag 中实际存在的官方文档、示例与代码。

## 0. 重要结论

在 `v2.0.5` 中：

1. **没有独立的 `agentscope-extensions-a2ui` 模块，也没有 `docs/v2/.../protocol/a2ui.md` 协议文档。**
2. A2UI 的官方落地方式是 **`agentscope-examples/agentscope-copilotkit` 示例中的一套端到端实现**：
   - 后端手写 A2UI v0.9 的 server-to-client 消息（`createSurface` / `updateDataModel` / `updateComponents`）；
   - 通过 AG-UI 的 `ACTIVITY_SNAPSHOT`（activity type = `a2ui-surface`）把消息送到浏览器；
   - 前端使用 CopilotKit v2 + `@copilotkit/a2ui-renderer` 的 `createCatalog` 渲染受信任的本地组件。
3. 官方文档层面，A2UI 只在架构博客 [`docs/v2/zh/blogs/how-to-build-agent-harness/04-controlled-execution.md#L401-L421`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/blogs/how-to-build-agent-harness/04-controlled-execution.md#L401-L421) 中作为概念被讨论，没有单独的协议接入文档。

## 1. 官方资料分布

| 资料 | 位置 | 说明 |
| --- | --- | --- |
| 全栈示例模块 | [`agentscope-examples/agentscope-copilotkit`](https://github.com/agentscope-ai/agentscope-java/tree/v2.0.5/agentscope-examples/agentscope-copilotkit) | AgentScope + AG-UI + CopilotKit v2，包含完整 A2UI 生成与渲染链路 |
| 示例 README | [`agentscope-examples/agentscope-copilotkit/README.md`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/README.md) | 运行方式与能力矩阵（“生成式 UI”一栏） |
| 后端 A2UI 包 | [`src/main/java/io/agentscope/examples/copilotkit/a2ui`](https://github.com/agentscope-ai/agentscope-java/tree/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui) | 目录、Schema、模型调用、消息归一化、确定性兜底 |
| 前端 A2UI 目录 | [`frontend/src/a2ui/workbenchCatalog.tsx`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/frontend/src/a2ui/workbenchCatalog.tsx) | `createCatalog` 自定义组件目录 |
| 架构博客 | [`docs/v2/zh/blogs/how-to-build-agent-harness/04-controlled-execution.md#L401-L421`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/blogs/how-to-build-agent-harness/04-controlled-execution.md#L401-L421) | 解释 A2UI 与 AG-UI 的职责边界 |

## 2. 整体链路

```text
用户自然语言
  │
  ▼
Agent 调用工具 render_dashboard(intent)
  │
  ▼
A2uiComposer.compose(intent, stateSnapshot, clientComponents)
  ├─ 依次尝试 A2uiModelClient（当前仓库仅有 DashScope 实现）
  ├─ BundledA2uiSchemaSource.parse(...) 提取并解析 JSON 数组
  ├─ A2uiOperations.normalize(...) 补齐 createSurface、校验组件
  └─ 全部失败 → A2uiFallbackSurface.build(...) 确定性兜底
  │
  ▼
WorkbenchState.recordA2uiSurface(...)
  └─ 把 operations 放入 payload["a2ui_operations"]，发出 CustomEvent("a2ui_surface")
  │
  ▼
WorkbenchAguiEventConverter
  └─ CustomEvent("a2ui_surface") → AguiEvent.ActivitySnapshot(type="a2ui-surface")
  │
  ▼
AG-UI SSE → 浏览器 CopilotKit A2UI renderer
  └─ 按 catalogId "agentscope.io:workbench" 找本地组件并渲染
```

## 3. 后端实现

### 3.1 共享 Catalog：`WorkbenchCatalog`

- 位置：[`WorkbenchCatalog.java`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/WorkbenchCatalog.java)
- 关键常量：
  - `CATALOG_ID = "agentscope.io:workbench"`，见 [`#L34-L35`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/WorkbenchCatalog.java#L34-L35)
  - `VERSION = "v0.9"`，见 [`#L37-L38`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/WorkbenchCatalog.java#L37-L38)
- 基础组件白名单：`Text / Card / Column / Row / List / Divider / Button / Image`，见 [`#L46-L49`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/WorkbenchCatalog.java#L46-L49)
- 自定义组件：`MetricTile / RiskGauge / TimelineStep / ApprovalCallout / StatBadge`，见 [`#L51-L53`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/WorkbenchCatalog.java#L51-L53)
- `grammar(clientComponents)` 生成给模型看的紧凑 A2UI v0.9 语法提示词，见 [`#L91-L100`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/WorkbenchCatalog.java#L91-L100)；基础提示词模板在 [`#L113-L150`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/WorkbenchCatalog.java#L113-L150)
- `inlineCatalogSchema(clientComponents)` 生成 A2UI v0.9 inline-catalog JSON Schema 形式，见 [`#L158-L238`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/WorkbenchCatalog.java#L158-L238)

### 3.2 编排器：`A2uiComposer`

- 位置：[`A2uiComposer.java`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/A2uiComposer.java)
- 按 `Ordered` 顺序遍历所有 `A2uiModelClient`，每次生成失败（无凭证、网络错误、JSON 非法、组件不在 catalog 等）都会继续尝试下一个，最后回退到 `A2uiFallbackSurface`，见 [`#L37-L90`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/A2uiComposer.java#L37-L90)。
- `compose()` 核心逻辑见 [`#L63-L90`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/A2uiComposer.java#L63-L90)：
  1. 生成 `surfaceId`（`workbench-` + 8 位 UUID）
  2. `schemaSource.systemPrompt(clientComponents)` 得到系统提示
  3. 拼入用户意图、`surfaceId` 和当前工作台状态 JSON
  4. 调模型、解析、返回 `A2uiSurface`

### 3.3 模型客户端：`A2uiModelClient`

- 接口：[`A2uiModelClient.java`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/A2uiModelClient.java)
- 当前 v2.0.5 仓库中只有一个实现：`DashScopeA2uiModelClient`，见 [`DashScopeA2uiModelClient.java#L35-L80`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/DashScopeA2uiModelClient.java#L35-L80)
  - 每次请求新建一个 `maxIters(1)` 的 `ReActAgent`，避免继承上一轮对话记忆；
  - 使用 `DASHSCOPE_API_KEY`，默认模型 `qwen-plus`，可通过 `agentscope.copilotkit.a2ui.dashscope.model` 覆盖。
- 注意：`A2uiComposer` 注释提到 “Gemini first, DashScope second”，但 v2.0.5 代码中未发现 Gemini 客户端实现，只有 DashScope 实现和兜底。

### 3.4 Schema 解析：`BundledA2uiSchemaSource`

- 位置：[`BundledA2uiSchemaSource.java`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/BundledA2uiSchemaSource.java)
- 系统提示由固定前缀 + `WorkbenchCatalog.grammar(clientComponents)` 组成，见 [`#L43-L48`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/BundledA2uiSchemaSource.java#L43-L48)
- `parse()` 从模型回复中提取 JSON 数组并交给 `A2uiOperations.normalize()`，见 [`#L50-L60`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/BundledA2uiSchemaSource.java#L50-L60)
- 提取容错顺序：`<a2ui-json>...</a2ui-json>` → ```` ```json ... ``` ```` → 首个 `[` 到最后一个 `]`，见 [`#L63-L82`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/BundledA2uiSchemaSource.java#L63-L82)

### 3.5 A2UI 消息构造与校验：`A2uiOperations`

- 位置：[`A2uiOperations.java`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/A2uiOperations.java)
- 构造消息：
  - `createSurface`：见 [`#L35-L40`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/A2uiOperations.java#L35-L40)
  - `updateDataModel`：见 [`#L42-L48`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/A2uiOperations.java#L42-L48)
  - `updateComponents`：见 [`#L50-L56`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/A2uiOperations.java#L50-L56)
  - `component` 节点构造：见 [`#L58-L68`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/A2uiOperations.java#L58-L68)
- `normalize()` 修复模型常见问题并做结构校验，见 [`#L114-L152`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/A2uiOperations.java#L114-L152)：
  - 强制 `version = v0.9`
  - 统一改写 `surfaceId`、强制 `catalogId`
  - 缺少 `createSurface` 时自动补在开头
  - 必须有 `updateComponents`
  - 组件必须有唯一 `id`、合法 `component` 名、存在 `root` 根节点
  - 未知组件类型直接抛错，交给上层尝试下一个模型/兜底

### 3.6 确定性兜底：`A2uiFallbackSurface`

- 位置：[`A2uiFallbackSurface.java`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/A2uiFallbackSurface.java)
- 不依赖模型，直接根据共享状态里的 `topic`、`metrics`、`plan.tasks`、`permissionAudit` 拼装 `Text / MetricTile / TimelineStep / ApprovalCallout / Divider / Row / Column`，见 [`#L37-L147`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/A2uiFallbackSurface.java#L37-L147)
- 返回的 operations 固定为 `createSurface` + `updateDataModel` + `updateComponents`，见 [`#L143-L147`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/A2uiFallbackSurface.java#L143-L147)

### 3.7 工具入口：`render_dashboard`

- 位置：[`WorkbenchTools.java#L160-L191`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/workbench/WorkbenchTools.java#L160-L191)
- `@Tool(name = "render_dashboard", stateInjected = true)`，参数只有 `intent`。
- 内部调用 `composer.compose(intent, workbench.snapshot(), workbench.getClientComponents())`，再调用 `workbench.recordA2uiSurface(...)`。
- Agent 系统提示要求模型需要图形化展示指标、计划进度或风险结论时调用该工具，见 [`AgentConfiguration.java#L244-L250`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/config/AgentConfiguration.java#L244-L250)。

### 3.8 状态与事件出口

- `WorkbenchState.recordA2uiSurface(...)`：
  - 把 `operations` 放入 `payload["a2ui_operations"]`（注释说明这是 `@copilotkit/react-core` 渲染器识别 A2UI 消息的精确 key）
  - 同时附带 `surfaceId`、`catalogId`、`intent`、`generatedBy` 等元数据
  - 发出 `CustomEvent("a2ui_surface")`
  - 见 [`WorkbenchState.java#L288-L312`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/workbench/WorkbenchState.java#L288-L312)
- `WorkbenchAguiEventConverter`：
  - 常量 `ACTIVITY_A2UI_SURFACE = "a2ui-surface"`，见 [`#L57-L58`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/workbench/WorkbenchAguiEventConverter.java#L57-L58)
  - `a2ui_surface` 分支转到 `emitSurface()`，见 [`#L75-L86`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/workbench/WorkbenchAguiEventConverter.java#L75-L86)
  - 发出 `AguiEvent.ActivitySnapshot(threadId, runId, "a2ui-" + surfaceId, "a2ui-surface", payload)`，见 [`#L117-L129`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/workbench/WorkbenchAguiEventConverter.java#L117-L129)

### 3.9 浏览器能力握手

- 前端通过 AG-UI `context` 上报自己能渲染的组件清单，description 固定为 `a2ui-inline-catalog`。
- 后端中间件读取该 context 并写入 `WorkbenchState.clientComponents`，见 [`WorkbenchEventMiddleware.java#L70-L80`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/workbench/WorkbenchEventMiddleware.java#L70-L80) 与 [`#L150-L165`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/workbench/WorkbenchEventMiddleware.java#L150-L165)
- `A2uiComposer` 生成提示词时只宣传这些组件，避免模型生成前端画不出的组件，见 [`WorkbenchCatalog.java#L91-L107`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/WorkbenchCatalog.java#L91-L107)。

## 4. 前端实现

### 4.1 启用 A2UI Renderer

- 位置：[`frontend/src/main.tsx#L13-L26`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/frontend/src/main.tsx#L13-L26)
- 在 `<CopilotKit>` 上显式传入：
  ```tsx
  a2ui={{ theme: workbenchA2uiTheme, catalog: workbenchCatalog }}
  ```
- 注释说明：自托管 AG-UI 后端没有 CopilotRuntime 的 `/info` 响应，因此通过显式 catalog 直接激活 A2UI renderer。

### 4.2 组件目录：`workbenchCatalog.tsx`

- 位置：[`frontend/src/a2ui/workbenchCatalog.tsx`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/frontend/src/a2ui/workbenchCatalog.tsx)
- `WORKBENCH_CATALOG_ID = "agentscope.io:workbench"`，与后端 `WorkbenchCatalog.CATALOG_ID` 对齐，见 [`#L11-L15`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/frontend/src/a2ui/workbenchCatalog.tsx#L11-L15)
- `workbenchDefinitions` 用 Zod 定义 5 个自定义组件的 props 契约，见 [`#L23-L82`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/frontend/src/a2ui/workbenchCatalog.tsx#L23-L82)
- `createCatalog(workbenchDefinitions, { ... }, { catalogId, includeBasicCatalog: true })` 合并 A2UI 基础组件（Text/Card/Row/Column/Button 等）与自定义组件，见 [`#L119-L230`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/frontend/src/a2ui/workbenchCatalog.tsx#L119-L230)
- 依赖 `@copilotkit/a2ui-renderer` 与 `zod3` 别名，见 [`frontend/package.json#L10-L30`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/frontend/package.json#L10-L30)

### 4.3 上报可渲染组件清单

- 位置：[`frontend/src/hooks/useDemoState.ts#L58-L66`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/frontend/src/hooks/useDemoState.ts#L58-L66)
- `useAgentContext({ description: "a2ui-inline-catalog", value: { catalogId, components: WORKBENCH_COMPONENT_NAMES } })`
- 后端 `WorkbenchEventMiddleware` 读取同名 description 的 context，完成能力握手。

### 4.4 结果展示

- `A2uiSurfacePanel.tsx` 只是右侧面板里展示最近一次 surface 的来源信息（surfaceId / catalogId / generatedBy / componentCount / intent），见 [`A2uiSurfacePanel.tsx#L14-L35`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/frontend/src/components/A2uiSurfacePanel.tsx#L14-L35)
- 真正的界面由 CopilotKit 的 A2UI renderer 根据 `ACTIVITY_SNAPSHOT(type="a2ui-surface")` 里的 `a2ui_operations` 在对话流中渲染。
- 共享状态里的 `a2ui` 元数据在 [`copilot/types.ts#L32-L39`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/frontend/src/copilot/types.ts#L32-L39) 定义（`A2uiSurfaceInfo`）。

## 5. 示例运行

来自 [`agentscope-copilotkit/README.md#L17-L45`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/README.md#L17-L45)：

```bash
export DASHSCOPE_API_KEY=your_key

# 后端
mvn -pl agentscope-examples/agentscope-copilotkit -am spring-boot:run

# 前端开发模式
cd agentscope-examples/agentscope-copilotkit/frontend
pnpm install
pnpm dev
```

- 后端默认端口 `8080`，AG-UI 前缀 `/agui`。
- 前端开发地址 `http://localhost:5173`，Vite 代理 `/agui` 到后端。
- 可测试指令见 [`frontend/src/components/ExampleGuide.tsx#L13-L40`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/frontend/src/components/ExampleGuide.tsx#L13-L40) 与 [`frontend/src/copilot/constants.ts#L40-L47`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/frontend/src/copilot/constants.ts#L40-L47)，例如：

```text
查一下 order-api 最近 1 小时的指标，然后用一块可视化界面展示关键指标、风险评分和当前计划进度。
```

## 6. 官方博客对 A2UI 的定位

[`docs/v2/zh/blogs/how-to-build-agent-harness/04-controlled-execution.md#L401-L421`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/blogs/how-to-build-agent-harness/04-controlled-execution.md#L401-L421) 指出：

- **AG-UI** 表达 Agent 与应用之间的双向流式交互事件（生命周期、文本、工具、状态、中断）。
- **A2UI** 让 Agent 输出声明式界面（表单、卡片、列表、动作），客户端用本地受信组件目录渲染，而不是执行模型生成的任意代码。
- 两者不互相替代：A2UI 描述“界面是什么”，AG-UI 处理“Agent 与应用如何交换事件”，A2UI payload 可以通过 AG-UI 或其他传输发送。

## 7. 注意事项

1. **A2UI 目前是示例级实现，不是框架级协议扩展**：没有 `agentscope-extensions-a2ui` 依赖，也没有 A2UI starter；复用到自己的项目时需要复制/改造 `a2ui` 包与前端 catalog。
2. 后端与前端通过固定 `catalogId = "agentscope.io:workbench"` 与固定组件名耦合，新增/删除组件必须同时改 [`WorkbenchCatalog.java`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/a2ui/WorkbenchCatalog.java) 与 [`workbenchCatalog.tsx`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/frontend/src/a2ui/workbenchCatalog.tsx)。
3. 浏览器通过 `a2ui-inline-catalog` context 上报组件清单，后端据此裁剪提示词；如果前端不上报，后端默认宣传全部服务端 catalog 组件。
4. 模型输出会经过结构校验；任何校验失败都会尝试下一个 `A2uiModelClient`，最终落到 `A2uiFallbackSurface`，因此 `render_dashboard` 始终能返回可渲染的 surface。
5. 发送给前端渲染器的 payload 必须包含 `a2ui_operations` 键，见 [`WorkbenchState.java#L303-L306`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/workbench/WorkbenchState.java#L303-L306)。
