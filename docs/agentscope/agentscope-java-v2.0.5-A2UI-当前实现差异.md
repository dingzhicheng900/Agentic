# AgentScope Java v2.0.5 A2UI 官方示例与当前实现差异报告

> **状态（2026-12-28）：改进清单已实施完成。** P1 全部与 P2 逐项决策后落地：
> 锁定 A2UI 1.0 并以契约测试钉死（决策 1）、只发 `createSurface` 画面不可变按轮次留痕（决策 2）、
> 服务端失败提示卡（决策 3）、校验器补齐 `Modal.trigger` 与 `children.componentId`（决策 4）、
> 快照 content 补 `surfaceId`/`catalogId`（P2-8）、action 回传协议化（P2-10，见
> `../../backend/agent/webagent/A2UI_ACTION_PROTOCOL.md`）；能力握手、自定义组件、composer、
> 配置节、安全审计经确认维持现状不做。实施边界见
> `backend/agent/webagent/src/main/resources/a2ui/_来源与说明.md` 的「契约边界」。
> 以下正文为实施前快照，行号与结论可能已漂移。

> 核查对象：
> - 官方调研文档：`agentscope-java-v2.0.5-A2UI-官方示例.md`（以下简称“调研文档”，官方侧以该文档及其引用的 GitHub 链接为准，未另行拉取 GitHub 源码）
> - 当前实现：`../../backend/agent/webagent` 的 A2UI 相关代码与资源、`frontend/agent` 的 A2UI 适配与挂载代码
>
> 核查日期：2026-12-28
> 说明：本报告只记录差异与改进方案，不修改任何业务代码、配置或其他文档。行号为当前工作区快照，后续可能漂移。

## 1. 摘要结论表

| 编号 | 维度 | 当前实现摘要 | 与官方示例的关系 | 差距等级 |
|---|---|---|---|---|
| C1 | Wire version / 消息形态 | A2UI 1.0：`version: "1.0"`，`createSurface` 内联 `components` 与 `dataModel` | 官方示例为 v0.9，`createSurface` + `updateDataModel` + `updateComponents` 分立消息；二者**不互通** | P1（若要求与官方示例直接互通则升为 P0） |
| C2 | 生成工具与模型调用 | 主 Agent 调 `render_a2ui(components, dataModel)`，直接生成 A2UI JSON | 官方为 `render_dashboard(intent)` + `A2uiComposer` + 独立 `A2uiModelClient` | P1 |
| B1/C8 | 生成失败兜底 | 校验失败只回错误给模型，不插帧；前端无画面记录时不渲染 | 官方有确定性 `A2uiFallbackSurface`，保证始终有可渲染 surface | P1 |
| B2 | 多模型/生成器抽象 | 无 `A2uiModelClient` / `A2uiComposer`，无多模型回退 | 官方按 `Ordered` 遍历模型客户端，失败换下一个，最后兜底 | P1 |
| B3 | 能力握手 | 未发现 `a2ui-inline-catalog` 上报与后端读取；后端固定宣传全部基础目录组件 | 官方前端经 AG-UI `context` 上报可渲染组件清单，后端按清单裁剪提示词 | P1 |
| B4/C13 | 消息类型与 surface 生命周期 | 后端只产出 `createSurface`；不产出 `updateComponents` / `updateDataModel` / `deleteSurface`，无删除清理 | 官方示例包含 `createSurface` / `updateDataModel` / `updateComponents`；生命周期能力更完整 | P1（update 能力）/ P2（delete 清理） |
| C9 | Schema 校验覆盖 | 用官方 A2UI 1.0 schema 校验，但只取 `createSurface.components`；未检查 `Modal.trigger`、动态 `ChildList.componentId` | 官方 `normalize` 做结构校验并拒绝未知组件；参考实现本身也非完整 schema 校验 | P1 |
| C3/B5 | catalogId 与组件白名单 | 使用官方基础目录 `https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json`，18 个官方基础组件；无自定义目录 | 官方固定 `agentscope.io:workbench`，8 个基础组件 + 5 个工作台自定义组件 | P2（需要领域组件时升为 P1） |
| C4 | surfaceId 方案 | `a2ui-` + sha256(toolCallId) 前 48 位，确定性派生 | 官方 `workbench-` + 8 位 UUID，随机生成 | P2 |
| C5/C12 | AG-UI 承载与快照元数据 | `ACTIVITY_SNAPSHOT(activityType="a2ui-surface")`，`content.a2ui_operations` 键一致；content 仅带 `toolCallId`/`toolName`，直接插帧 | 官方同样用 `a2ui-surface` + `a2ui_operations`，但由 `CustomEvent("a2ui_surface")` 转出，content 另带 `surfaceId`/`catalogId`/`intent`/`generatedBy` | P2 |
| C6/D2 | 数据模型绑定与 action 回传 | `@path` 绑定 + Button `action.event`；自定义 `forwardedProps.a2uiAction` 回传、`user_action` 落库、刷新回填 | 调研文档未描述官方 action 回传实现；当前实现自有链路属额外能力，非标准契约 | P2（跨生态动作互通时升为 P1） |
| C7 | 前端渲染集成 | `@a2ui/react` + `@a2ui/web_core` 0.17.0，`MessageProcessor([basicCatalog])`，assistant-ui 独立挂载组件 | 官方为 CopilotKit v2 + `@copilotkit/a2ui-renderer` 的 `createCatalog` | P2 |
| A1-A4 | AG-UI 承载、后端生成 surfaceId/catalogId、校验后下发、本地受信组件 | 已对齐核心安全模型与事件外壳 | 与调研文档一致或原则一致 | P2（已对齐，保持） |
| E1 | 官方示例自身定位 | 当前按 A2UI 1.0 官方 schema 自建实现 | 官方示例是 v0.9 示例级实现，无独立 A2UI 模块/协议文档 | P2（信息性） |

## 2. 逐项差异

### 2.1 已对齐

#### A1. AG-UI 承载外壳与 `a2ui_operations` 键已对齐
- **结论与影响**：两端都把 A2UI 操作放进 AG-UI `ACTIVITY_SNAPSHOT`，`activityType` 为 `a2ui-surface`，`content.a2ui_operations` 为 A2UI 消息数组；当前前端据此拦截并喂给渲染器。事件外壳对齐，但快照元数据与内部消息版本不同（见 C1、C5）。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiRunEvents.java:103-108`（构造 `content`、`a2ui_operations`、`ActivitySnapshot`）；`frontend/agent/src/adapters/a2ui/a2ui-mapping.ts:11-16,41-60`（`A2UI_ACTIVITY_TYPE`、`isA2uiSnapshot`、`snapshotOperations`）。
- **官方文档/示例位置**：调研文档 §2（L43-L48）、§3.8（L124-L132）、§7.5（L209）；`WorkbenchState.java#L288-L312`、`WorkbenchAguiEventConverter.java#L57-L86,L117-L129`。
- **差距等级**：P2（已对齐，保持；版本与元数据差异另列）。
- **可选改进方向**：保持 `a2ui-surface` 与 `a2ui_operations` 键不变，补充契约测试覆盖字段演进；若需要与官方示例的消费方互通，再按 C1/C5 评估版本与元数据适配。

#### A2. 后端强制生成 surfaceId/catalogId/version，不信任模型
- **结论与影响**：当前 `A2uiSurfaces` 在构造 `createSurface` 时固定写入 `surfaceId`、`catalogId` 与顶层 `version`；官方 `A2uiOperations.normalize()` 同样强制改写/补齐 `version`、`surfaceId`、`catalogId`。设计原则一致，差异在于版本号和 surfaceId 生成算法（见 C1、C4）。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiSurfaces.java:87-100,102-121`；`A2uiCatalog.java:25,35-44`。
- **官方文档/示例位置**：调研文档 §3.5（L101-L107）；`A2uiOperations.java#L114-L152`。
- **差距等级**：P2（原则已对齐）。
- **可选改进方向**：保持“模型不决定 surfaceId/version/catalogId”的边界；把版本常量抽成单一配置点，避免升级 A2UI 规范时散落修改。

#### A3. 本地受信组件目录与“不执行模型生成代码”的安全模型已对齐
- **结论与影响**：当前后端只接受并经 schema 校验 A2UI JSON，前端只通过本地 `@a2ui/react`/`@a2ui/web_core` 基础目录组件渲染；未发现执行模型生成的任意代码或动态脚本的路径。与官方“声明式界面 + 客户端本地受信组件目录”的定位一致。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiValidator.java:18-49,52-76`；`frontend/agent/src/adapters/a2ui/session-a2ui.ts:1-3,83-104`；`frontend/agent/src/features/thread/parts/A2uiSurfacePart.tsx:122-135`。
- **官方文档/示例位置**：调研文档 §6（L197-L201）、§3.1（L57-L66）、§4.2（L151-L157）。
- **差距等级**：P2（已对齐；残余风险见 §2.4 D3 与 §4）。
- **可选改进方向**：继续保持组件目录本地白名单；对模型可控的 `Image/Video/AudioPlayer` URL、Markdown 链接及 catalog `functionCall`（如 `openUrl`）做安全评审与策略配置。

#### A4. 校验失败不把坏数据发给前端，并向模型返回可读错误
- **结论与影响**：当前在事件流插帧前用同一 `A2uiValidator` 校验，失败只记日志、不插 `ACTIVITY_SNAPSHOT`；工具返回同样校验结论给模型，引导模型修正后重试。与官方“校验失败进入失败分支”一致；官方额外有兜底 surface（当前缺失，见 B1）。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiRunEvents.java:66-101`；`RenderA2uiTool.java:52-77`；`AskUserTool.java:53-77`。
- **官方文档/示例位置**：调研文档 §3.5（L101-L107）、§7.4（L208）；`A2uiComposer.java#L37-L90`。
- **差距等级**：P2（原则已对齐；兜底缺失见 B1）。
- **可选改进方向**：保持“同一校验器、同一份构造”的单一事实来源；补上 B1 的兜底路径，使失败时用户侧也有确定结果。

#### A5. 前后端 schema 版本一致性有机械保障
- **结论与影响**：后端三份 A2UI schema 从 `@a2ui/web_core` 0.17.0 逐字节复制，前端有 `schema-parity.test.ts` 做逐字节比对，降低后端校验 schema 与前端渲染器 schema 漂移的风险。这与官方示例“前后端共享组件契约”的意图一致，但官方是靠固定 catalogId 与手工同步。  
- **当前实现位置**：`backend/agent/webagent/src/main/resources/a2ui/_来源与说明.md:3-15`；`frontend/agent/src/adapters/a2ui/schema-parity.test.ts:4-28`；`backend/agent/webagent/src/main/resources/a2ui/catalog.json:4,7`。
- **官方文档/示例位置**：调研文档 §3.1（L57-L66）、§4.2（L151-L157）、§7.2（L206）。
- **差距等级**：P2（已对齐，保持）。
- **可选改进方向**：升级 `@a2ui/web_core` 时保留该测试，并同步检查前端 `MessageProcessor` 行为变化；可考虑把 schema 来源版本写入运行期日志/健康检查。

### 2.2 缺失

#### B1. 缺少确定性兜底 surface（对应官方 `A2uiFallbackSurface`）
- **结论与影响**：当前 `render_a2ui` 若模型参数非法、缺 `components`、或校验不通过，`A2uiRunEvents` 直接返回 `null`，不插快照；工具返回错误文本让模型重试。若模型重试仍失败，运行结束后前端在对应工具调用位置没有 `record`，`A2uiSurfacePart` 对已完成状态直接 `return null`，用户可能只看到工具调用行/错误文本，而看不到任何画面或失败提示。官方示例则在所有模型客户端失败后构造确定性 fallback surface，保证 `render_dashboard` 始终返回可渲染界面。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiRunEvents.java:67-112`（失败返回 `null`）；`RenderA2uiTool.java:55-58`；`frontend/agent/src/features/thread/parts/A2uiSurfacePart.tsx:92-106`（无记录且非 running/requires-action 时返回 `null`）。
- **官方文档/示例位置**：调研文档 §2（L39-L40）、§3.6（L109-L113）、§7.4（L208）；`A2uiFallbackSurface.java#L37-L147`。
- **差距等级**：P1。
- **可选改进方向**：为 `render_a2ui` 增加服务端确定性兜底（例如基于原始 tool 参数/错误生成错误提示卡或安全占位画面），并作为独立 `createSurface` 下发；或由前端在“工具已结束、无画面记录、且工具结果为校验失败”时渲染明确的失败卡片，而不是静默消失。兜底内容同样走 `A2uiValidator`。

#### B2. 缺少独立 A2UI 生成器抽象与多模型回退
- **结论与影响**：当前没有 `A2uiModelClient` / `A2uiComposer` 对应结构；A2UI 画面由主对话模型在工具调用参数中直接生成，模型不可用、输出非法或组件不合法时只能依赖主 Agent 的工具重试，无法切换到备选模型，也没有“每次请求新建独立模型客户端、不继承上一轮记忆”的隔离策略。官方示例把生成放到独立 composer/model client 链路中，按序尝试多个客户端后兜底。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:121-153`（只注册 `AskUserTool`/`RenderA2uiTool` 到主 Agent）；`RenderA2uiTool.java:25-43,52-77`；未发现 `A2uiModelClient`/`A2uiComposer` 类（检索范围：`../../backend/agent/webagent/src/main`、`frontend/agent/src`，关键词 `A2uiComposer`、`A2uiModelClient`、`A2uiFallback`、`DashScope`）。
- **官方文档/示例位置**：调研文档 §2（L33-L42）、§3.2（L68-L76）、§3.3（L78-L84）、§7.4（L208）。
- **差距等级**：P1。
- **可选改进方向**：若继续“主 Agent 直接生成”，应明确这是有意取舍并在工具层补足重试/兜底与超时；若需要高可靠生成，可引入 `A2uiComposer` 抽象、独立 A2UI 模型客户端（可配置模型、单轮隔离）与 composer 级 fallback，且仍把最终消息交给同一 `A2uiValidator`。

#### B3. 缺少 `a2ui-inline-catalog` 能力握手
- **结论与影响**：当前前端没有向 AG-UI 请求上报可渲染组件清单的代码，后端也没有读取 AG-UI `RunAgentInput.context` 来裁剪组件目录的代码；`RenderA2uiTool` 的描述固定宣传后端 `catalog.json` 的全部 18 个基础组件。由于当前前后端静态使用同一套官方基础目录，短期不会产生“后端生成前端画不出”的错配；但一旦前端裁剪组件、引入自定义目录或版本不同步，缺少运行时握手会导致生成不受支持的组件。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiCatalog.java:111-138`（工具描述遍历全部 `components`）；`RenderA2uiTool.java:25-43`；`ChatService.java:95-100`（只从 `forwardedProps` 取动作，未读取 `input.getContext()`）；`A2uiActionInput.java:45-72`。前端检索 `inline-catalog`、`clientComponents`、`useAgentContext` 未发现对应实现（检索范围：`../../frontend/agent/src`、`backend/agent/webagent/src/main`）。
- **官方文档/示例位置**：调研文档 §3.9（L134-L138）、§4.3（L159-L163）、§7.3（L207）；`WorkbenchEventMiddleware.java#L70-L80,L150-L165`、`useDemoState.ts#L58-L66`。
- **差距等级**：P1。
- **可选改进方向**：前端通过 AG-UI `context` 上报 `{ description: "a2ui-inline-catalog", value: { catalogId, components } }`；后端在 run 级读取该 context，写入运行上下文，并让 `A2uiCatalog` 的提示词生成与 `A2uiValidator` 的允许组件集合都按该清单裁剪；未上报时保持当前“默认全部基础目录组件”的兼容行为。

#### B4. 后端未实现 `updateComponents` / `updateDataModel` / `deleteSurface` 消息流
- **结论与影响**：后端只构造一条 `createSurface`（组件与数据模型内联），没有增量更新组件、更新数据模型或删除 surface 的生成/下发路径；`render_a2ui` 工具描述也明确“一次调用创建一个新画面，不支持更新已有画面”。这限制了多轮增量 UI、已有画面局部更新和 surface 清理能力。当前前端仅在自己生成的“刷新回填”路径里使用 `updateDataModel`。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiSurfaces.java:87-100,113-121`；`A2uiCatalog.java:119`（工具描述“不支持更新已有画面”）；`A2uiRunEvents.java:103-108`（只发单条 operation）；`frontend/agent/src/adapters/a2ui/a2ui-mapping.ts:150-170`（前端生成 `updateDataModel` 用于回填）。
- **官方文档/示例位置**：调研文档 §2（L39-L40）、§3.5（L96-L107）；`A2uiOperations.java#L35-L56`、`A2uiFallbackSurface.java#L143-L147`。
- **差距等级**：P1（更新能力缺失）；删除/清理可视为 P2。
- **可选改进方向**：明确 A2UI 1.0 的会话内消息模型：若需要迭代式 UI，给工具增加“新建 vs 更新”语义或由 composer 返回多条消息；逐条校验并维护 `surfaceId` 生命周期；在会话结束/新画面替换时考虑 `deleteSurface` 或渲染器侧清理策略。若确定只做一次性画面，应在对外契约中写明并保留 schema 扩展位。

#### B5. 缺少自定义组件目录与前端 `createCatalog` 契约
- **结论与影响**：当前只使用官方基础目录的 18 个组件，没有官方示例中的 `MetricTile / RiskGauge / TimelineStep / ApprovalCallout / StatBadge` 等业务组件，也没有前端 `createCatalog(..., { includeBasicCatalog: true })` 与 Zod props 契约。好处是组件集更贴近 A2UI 1.0 官方基础规范且无需自定义组件实现；代价是无法表达官方示例那种领域化仪表盘组件，后续新增自定义组件也缺少前后端统一注册/校验机制。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiCatalog.java:25,35-44`；`backend/agent/webagent/src/main/resources/a2ui/catalog.json:9-...`（18 个组件定义）；`frontend/agent/src/adapters/a2ui/session-a2ui.ts:1-3,83-85`；`frontend/agent/package.json:15-16`（仅 `@a2ui/react`/`@a2ui/web_core`）。
- **官方文档/示例位置**：调研文档 §3.1（L57-L66）、§4.2（L151-L157）、§7.2（L206）；`workbenchCatalog.tsx#L11-L230`。
- **差距等级**：P2（若产品需要领域组件则升为 P1）。
- **可选改进方向**：如需自定义组件，新增独立 `catalogId`，后端增加对应 catalog schema/组件签名与校验资源，前端用 `createCatalog` + Zod 定义注册同名组件，并增加前后端组件名/ID 一致性测试；同时把该自定义 catalog 纳入 B3 的能力握手。

#### B6. 缺少 A2UI 专用配置项
- **结论与影响**：`application.yml` 未发现 A2UI 模型、A2UI 开关、catalogId、超时/重试等配置；当前 A2UI 生成复用主对话模型（`OPENAI_*` 配置），与普通对话共享模型参数。官方示例将 A2UI DashScope 模型单独配置（`agentscope.copilotkit.a2ui.dashscope.model`）。  
- **当前实现位置**：`backend/agent/webagent/src/main/resources/application.yml:1-128`（无 A2UI 配置节）；`backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:67-75`（主模型配置）。
- **官方文档/示例位置**：调研文档 §3.3（L78-L84）、§5（L171-L189）。
- **差距等级**：P2。
- **可选改进方向**：引入 `webagent.a2ui.*` 配置（启用开关、模型、最大重试、是否兜底、catalogId 等），默认值保持当前行为；接入配置后与 B2 的 composer/model client 设计保持一致。

### 2.3 行为差异

#### C1. Wire version 与消息形态不同：A2UI 1.0 内联消息 vs 官方示例 v0.9 分立消息
- **结论与影响**：当前所有 A2UI 消息顶层 `version` 固定为 `"1.0"`（`A2uiSurfaces.java:99,120`），组件和初始数据模型作为 `createSurface.components` / `createSurface.dataModel` 内联（`A2uiSurfaces.java:87-100,113-121`），与 `agent_to_renderer.json` 的 A2UI 1.0 schema 一致。官方调研文档描述的是 A2UI v0.9：`version = "v0.9"`，通过 `createSurface`、`updateDataModel`、`updateComponents` 三类消息构造，`normalize()` 强制 v0.9。直接后果是：当前 payload 不能被官方示例/`@copilotkit/a2ui-renderer` 的 v0.9 链路消费，官方示例的 prompt、fallback、校验器也不能直接复用；反之亦然。当前内部前后端同为 1.0，因此内部链路自洽。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiSurfaces.java:87-100,113-121`（`"1.0"`、内联 `components`/`dataModel`）；`backend/agent/webagent/src/main/resources/a2ui/agent_to_renderer.json:16-63,94-145`（1.0 消息定义）；`backend/agent/webagent/src/main/resources/a2ui/catalog.json:4`（`protocolVersion: "1.0"`）；`frontend/agent/package.json:15-16`。
- **官方文档/示例位置**：调研文档 §0（L11-L14）、§2（L39-L40）、§3.1（L60-L62）、§3.5（L96-L107）；`WorkbenchCatalog.java#L37-L38`、`A2uiOperations.java#L35-L56,L114-L152`。
- **差距等级**：P1；如果“与官方示例/CopilotKit 渲染器直接互通”是硬性目标，则升为 P0。
- **可选改进方向**：先明确目标规范版本：若以 A2UI 1.0 为准，保留当前实现并把“与 v0.9 示例不互通”写入契约，同时升级官方参考文档/示例；若需兼容官方示例，增加 v0.9 消息适配层（输出 `createSurface` + `updateDataModel` + `updateComponents`，版本 `v0.9`，catalogId 对齐），不要让两种版本的 payload 在同一渲染链路混用。

#### C2. 工具形态不同：`render_a2ui(components, dataModel)` vs `render_dashboard(intent)`
- **结论与影响**：当前 `render_a2ui` 由主 Agent 直接生成完整 `components` 邻接表和可选 `dataModel`，工具参数本身承载全部 A2UI JSON；`A2uiCatalog` 的工具描述内嵌示例、目录 instructions 与自动生成的组件签名，帮助模型直接写出合法报文。官方示例的 `render_dashboard` 只有一个 `intent` 参数，内部调用 `A2uiComposer.compose(intent, stateSnapshot, clientComponents)`，由 composer 拼系统提示、用户意图、surfaceId 和工作台状态，再调用专门的 A2UI 模型生成。当前方式链路短、无需额外模型调用，但主模型在生成普通对话的同时生成大段 UI JSON，token/上下文负担更重，且缺少独立 composer 层的系统提示隔离、状态快照注入和模型回退。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/RenderA2uiTool.java:25-43`（参数 schema：`components`、`dataModel`）；`A2uiCatalog.java:83-104,111-138`（示例与工具描述）；`backend/agent/webagent/src/main/resources/prompts/AGENTS.md:4`（提示模型使用 `render_a2ui`）。
- **官方文档/示例位置**：调研文档 §2（L33-L42）、§3.2（L68-L76）、§3.7（L115-L120）。
- **差距等级**：P1。
- **可选改进方向**：评估是否改为 `intent` 驱动的 composer 工具；若保留直接生成，可考虑：把工具描述再精简、增加工具参数校验失败后的重试提示、限制单次组件规模，并在主 Agent 层为 A2UI 生成设置独立超时/重试与兜底。

#### C3. catalogId 与组件白名单不同
- **结论与影响**：当前 `catalogId` 是官方基础目录 URL（`https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json`），组件白名单来自官方 `catalog.json` 的 18 个基础组件（Text/Image/Icon/Video/AudioPlayer/Row/Column/List/Card/Tabs/Modal/Divider/Button/TextField/CheckBox/ChoicePicker/Slider/DateTimeInput）。官方示例使用固定 `agentscope.io:workbench`，基础白名单为 Text/Card/Column/Row/List/Divider/Button/Image，并叠加 5 个自定义组件。差异导致：当前可生成更广的官方基础组件，但没有官方示例的业务组件；前端只能解析官方基础目录；后端工具描述与校验白名单都固定为官方目录，无法按客户端目录切换。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiCatalog.java:25,35-44,133-137`；`backend/agent/webagent/src/main/resources/a2ui/catalog.json:4,7,9-...`；`frontend/agent/src/adapters/a2ui/session-a2ui.ts:83-85`。
- **官方文档/示例位置**：调研文档 §3.1（L59-L66）、§4.2（L153-L157）、§7.2（L206）。
- **差距等级**：P2（需要官方工作台自定义组件或跨生态复用时升为 P1）。
- **可选改进方向**：定义产品自己的 catalogId 与组件白名单；如果决定只用官方基础目录，明确记录“不实现 workbench 自定义组件”；如引入自定义目录，与 B3/B5 一并做前后端组件清单、schema 与 capability handshake 的一致性校验。

#### C4. surfaceId 生成方案不同
- **结论与影响**：当前 `surfaceIdFor(toolCallId)` 用 `"a2ui:" + toolCallId` 做 SHA-256，取前 48 个 hex 字符并加 `a2ui-` 前缀（总长 53），确定性派生，使事件流与工具校验无需通信即可得到同一个 surfaceId；官方用 `workbench-` + 8 位 UUID 随机生成。当前方案在单次运行内可稳定关联 toolCallId 与 surfaceId，便于落库/replay；但长度较长，且若同一会话/渲染器生命周期内出现重复 toolCallId，会生成同一 surfaceId，触发渲染器“已存在”路径（前端 `apply` 已用 `processor.getSurface(surfaceId)` 跳过重复创建，但可能带来画面归属混淆）。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiSurfaces.java:102-111`；`frontend/agent/src/adapters/a2ui/session-a2ui.ts:139-145`。
- **官方文档/示例位置**：调研文档 §3.2（L72-L74）；`A2uiComposer.java#L63-L90`。
- **差距等级**：P2。
- **可选改进方向**：继续使用确定性 surfaceId 时，在派生输入中纳入会话/运行维度或校验 toolCallId 唯一性并处理碰撞；若希望与 A2UI 规范的“renderer 生命周期内全局唯一”更接近，可改为服务端随机 UUID 并显式保持事件与落库一致。

#### C5. 快照 content 元数据与 messageId 命名不同
- **结论与影响**：当前 `ActivitySnapshot.content` 为 `{ toolCallId, toolName, a2ui_operations }`，`messageId` 为 `"a2ui-surface-" + toolCallId`，`replace = true`；前端从 `a2ui_operations` 的第一个 `createSurface` 提取 `surfaceId`。官方示例 `recordA2uiSurface` 的 payload 除 `a2ui_operations` 外还带 `surfaceId`、`catalogId`、`intent`、`generatedBy` 等元数据，`messageId` 为 `"a2ui-" + surfaceId`。当前自定义前端不依赖额外元数据，内部工作正常；但任何按官方示例字段读取 `surfaceId`/`catalogId`/`intent`/`generatedBy` 的通用消费方/日志/面板会读不到。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiRunEvents.java:103-108`；`frontend/agent/src/adapters/a2ui/a2ui-mapping.ts:11-16,34-38,62-74`（从 operations 提取 surfaceId）。
- **官方文档/示例位置**：调研文档 §2（L43-L48）、§3.8（L124-L132）、§4.4（L165-L169）；`WorkbenchState.java#L288-L312`、`WorkbenchAguiEventConverter.java#L117-L129`、`copilot/types.ts#L32-L39`。
- **差距等级**：P2。
- **可选改进方向**：在 `content` 中补充 `surfaceId`、`catalogId`（必要时 `intent`/`generatedBy`），保持 `a2ui_operations` 为唯一渲染入口；统一 `messageId` 规则并与前端解析解耦；补一条快照契约测试固定字段。

#### C6. action 回传链路为自定义实现，官方调研文档未给出对应规范说明
- **结论与影响**：当前前端在用户点击带 `action` 的 Button 后，由 `@a2ui/web_core` `MessageProcessor` 的 action handler 生成动作载荷，经 `thread.append` 的 `runConfig.custom.a2uiAction.userAction` 透传到后端 `forwardedProps`（兼容顶层 `a2uiAction`）；后端 `A2uiActionInput` 提取后转成中文动作文本注入模型，并落库 `messages.kind=user_action` 的展示消息。调研文档只明确 A2UI 输出声明式界面与动作，以及前端 CopilotKit 渲染器，未描述官方示例的 action 回传传输格式；因此无法确认当前自定义 `forwardedProps.a2uiAction` 是否符合官方示例或标准 A2UI action envelope。  
- **当前实现位置**：`frontend/agent/src/adapters/a2ui/action-send.ts:5-9,61-91`；`frontend/agent/src/features/thread/SessionThread.tsx:131-150`；`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiActionInput.java:24-29,45-72`；`backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:93-115,255-259`。
- **官方文档/示例位置**：调研文档 §4.4（L165-L169）、§6（L197-L201）；文档未给出 action 回传字段/传输位置（`A2uiSurfacePanel.tsx#L14-L35` 仅描述来源信息展示）。
- **差距等级**：P2（若要求与官方/标准 A2UI 客户端动作互通则升为 P1）。
- **可选改进方向**：梳理并文档化当前 `a2uiAction` 契约；如后续需要标准互通，增加标准 action 消息的适配/归一化层，把标准字段映射到当前内部 `A2uiUserAction`；保持对 `forwardedProps` 的不可信输入校验与体积限制。

#### C7. 前端渲染集成不同：assistant-ui + `@a2ui/react` vs CopilotKit + `@copilotkit/a2ui-renderer`
- **结论与影响**：当前前端没有使用 CopilotKit 或 `@copilotkit/a2ui-renderer`，而是使用 `@a2ui/react` 的 `A2uiSurface` 与 `@a2ui/web_core` 的 `MessageProcessor([basicCatalog])`，并拦截 `ACTIVITY_SNAPSHOT` 防止 assistant-ui 内置 A2UI 管线按自家方言解析；画面通过 assistant-ui 工具 registry 的 `type: 'backend'`、`display: 'standalone'` 注册为 `A2uiSurfacePart`。官方示例是 CopilotKit v2 上显式传 `a2ui={{ theme, catalog }}`，用 `createCatalog` 合并基础组件与自定义组件，由 CopilotKit renderer 在对话流渲染。当前方案能工作且与 A2UI 1.0 官方包 schema 对齐，但自定义粘合代码更多，不能直接复用官方 CopilotKit 示例。  
- **当前实现位置**：`frontend/agent/package.json:15-16`；`frontend/agent/src/adapters/a2ui/session-a2ui.ts:1-3,83-104`；`frontend/agent/src/adapters/a2ui/a2ui-mapping.ts:211-233`（拦截操作符）；`frontend/agent/src/features/thread/SessionThread.tsx:16-35`；`frontend/agent/src/features/thread/parts/A2uiSurfacePart.tsx:71-144`。
- **官方文档/示例位置**：调研文档 §4.1（L142-L149）、§4.2（L151-L157）、§4.3（L159-L163）、§4.4（L165-L169）。
- **差距等级**：P2。
- **可选改进方向**：若前端栈不迁移，继续把当前适配层做成稳定的 renderer adapter，并把拦截/重放/提交逻辑文档化；若计划迁移 CopilotKit，先完成 C1 版本与 C3 目录对齐，再用官方 `createCatalog` 替换 `MessageProcessor` 集成并做回归。

#### C8. 校验失败后的前端错误呈现不同
- **结论与影响**：当前后端校验失败只记日志、不给前端错误快照；前端在工具已完成且无 `record` 时返回 `null`，只有“渲染器报错”才显示“未能显示”状态。用户可能只看到过程区工具调用返回的校验错误文本（若折叠/收起则更不显眼），没有明确的界面级失败占位。官方示例在生成/校验失败时落确定性 fallback surface，界面始终有内容。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiRunEvents.java:95-101`；`frontend/agent/src/features/thread/parts/A2uiSurfacePart.tsx:92-120`；`frontend/agent/src/features/thread/copy.ts:33`（A2UI 三态文案）。
- **官方文档/示例位置**：调研文档 §3.6（L109-L113）、§7.4（L208）。
- **差距等级**：P1。
- **可选改进方向**：区分“工具进行中”“工具已结束但无画面”两种状态，对已结束无画面且工具结果为校验失败的情况展示失败卡片/重试提示；与 B1 共用兜底消息，避免用户误以为界面丢失。

#### C9. 校验器覆盖范围存在缺口（仅 `createSurface`、缺少部分子引用检查）
- **结论与影响**：`A2uiValidator.validate()` 通过 `componentsOf(message)` 只读取 `message.createSurface.components`，其余消息类型（`updateComponents` / `updateDataModel` / `deleteSurface` / 函数调用响应）即使通过 schema 也不会进入组件名预检、root 检查、子节点引用检查和 id 合法性检查；当前后端只构造 `createSurface`，所以暂时不触发，但一旦支持 B4 的更新消息就会失效。组合规则中 `missingChildRefs` 检查 `child`、`content`、数组形式 `children`、`tabs[].child`，未检查：① `Modal.trigger`（catalog 中 Modal 定义要求 `trigger` 为 Child，`catalog.json:348-366`）；② `ChildList` 对象形式的 `componentId`（`common_types.json:78-100`，如 List/Row/Column 的动态模板）。这些引用不存在的组件时，schema 校验本身不会报错，后端会放行，可能把坏报文发给前端，最终由前端渲染器报错并显示“未能显示”。另外错误文案对 `content` 也写“child 引用”，只是文案不准。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiValidator.java:52-76`（validate 流程）、`113-121`（`componentsOf` 仅取 createSurface）、`133-162`（`missingChildRefs` 覆盖的字段）；`catalog.json:348-366`；`common_types.json:78-100`。
- **官方文档/示例位置**：调研文档 §3.5（L101-L107，`normalize` 结构校验）；当前实现的官方 schema 定义 `agent_to_renderer.json:94-145`（update 消息类型）、`catalog.json:348-366`、`common_types.json:78-100`。
- **差距等级**：P1（边界组件/动态列表引用）；其余为 P2。
- **可选改进方向**：把组合校验按消息类型分派：`createSurface.components` 与 `updateComponents.components` 共用组件检查；`updateDataModel`/`deleteSurface` 校验 surfaceId 存在性（或由生命周期状态机负责）；补齐 `Modal.trigger` 与 `children.componentId` 引用检查，并覆盖单测；统一错误文案字段名。

#### C10. 前端兼容非标准平铺 `action` 形状，与后端 schema 接受范围不一致
- **结论与影响**：前端 `actionBindingsOf` 同时识别 `action: { event: { name, context } }`（A2UI 1.0 schema 标准形状）和 `action: { name, context }`（平铺形状）；后端 `A2uiValidator` 使用 1.0 `common_types.json#/$defs/Action`，只允许 `event` 或 `functionCall`，平铺形状会被 schema 拒绝。因此当前仅前端对历史数据/非标准输出宽容，模型新输出的平铺 action 无法通过后端校验；两者容错策略不完全一致。  
- **当前实现位置**：`frontend/agent/src/adapters/a2ui/a2ui-mapping.ts:172-201`（双形状兼容）；`../../backend/agent/webagent/src/main/resources/a2ui/common_types.json`（Action 定义，`oneOf: event | functionCall`）；`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiValidator.java:52-76`。
- **官方文档/示例位置**：调研文档 §3.5（L96-L107，官方构造 `action` 的示例形态见 `A2uiOperations.java#L58-L68`）；current 官方 schema `common_types.json`。
- **差距等级**：P2。
- **可选改进方向**：明确标准形状只使用 `action.event`/`action.functionCall`，前端兼容仅用于历史回放并在注释中标注；如果确实需要兼容旧模型输出，可在后端归一化而不是放宽 schema，避免校验器与渲染器接受范围分叉。

#### C11. 模型配置来源不同（主模型 OpenAI vs 官方独立 DashScope 模型客户端）
- **结论与影响**：当前 `AgentConfig` 使用 `OPENAI_API_KEY` / `OPENAI_BASE_URL` / `OPENAI_MODEL` 构造唯一 `OpenAIChatModel`，A2UI 生成复用该模型；官方示例的 A2UI 生成使用 `DASHSCOPE_API_KEY`、默认 `qwen-plus`，可通过配置覆盖，且每次新建 `maxIters(1)` 的独立 `ReActAgent`。这属于示例架构差异：当前实现与主对话共享模型和记忆，官方示例为 A2UI 生成隔离模型调用。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:67-75`；`backend/agent/webagent/src/main/resources/application.yml:1-128`；`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/RenderA2uiTool.java:25-43`。
- **官方文档/示例位置**：调研文档 §3.3（L78-L84）、§7.1（L205）。
- **差距等级**：P2。
- **可选改进方向**：若采用 B2 的 composer/model client，增加独立模型配置与凭据隔离；若保持共享主模型，至少提供 A2UI 工具级超时、重试、开关与日志，便于定位模型生成质量。

#### C12. 事件产生方式不同：直接插帧 vs 官方 CustomEvent 转换器
- **结论与影响**：当前 `A2uiRunEvents.attach()` 在事件流中检测 A2UI 工具的 `TOOL_CALL_END`，直接构造并插入 `AguiEvent.ActivitySnapshot`（`A2uiRunEvents.java:44-64`）；官方示例在工具内调用 `WorkbenchState.recordA2uiSurface()` 发出 `CustomEvent("a2ui_surface")`，再由 `WorkbenchAguiEventConverter` 转成 `ActivitySnapshot`。当前方式更直接、无需通用 custom event 总线，但把 A2UI 逻辑耦合在运行事件流包装器里；任何非 SSE 事件消费路径（如其他传输/日志回放）需要复用同一包装器才能看到快照。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiRunEvents.java:44-64`；`backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:141-145`（`transformDeferred(a2uiEvents::attach)`）。
- **官方文档/示例位置**：调研文档 §2（L43-L51）、§3.8（L124-L132）。
- **差距等级**：P2。
- **可选改进方向**：保持直接插帧的同时，把“画面已产生”抽成可复用的领域事件/回调，供 SSE、持久化、未来其他传输共用；避免事件流包装器成为唯一入口。

### 2.4 当前实现额外能力

#### D1. `ask_user` 固定版式提问卡片
- **结论与影响**：当前除 `render_a2ui` 外还提供 `ask_user(question, options)`，由后端固定构造 `Card > Column > Text + 选项 Button/输入框 + 提交 Button` 的 A2UI 1.0 画面，选项按钮动作名为 `ask_user_submit`，自由输入通过 `/answer` 绑定 dataModel。官方示例只描述 `render_dashboard`，未提供 `ask_user` 工具；这是当前额外能力，能稳定规避模型自绘卡片格式错误，但需要与官方目录/校验器持续保持兼容。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/AskUserTool.java:21-95`；`A2uiSurfaces.java:36-37,48-81`；`A2uiRunEvents.java:26,76-83`；`backend/agent/webagent/src/main/resources/prompts/AGENTS.md:4,7`；`frontend/agent/src/shared/constants/a2ui.ts:6-15`。
- **官方文档/示例位置**：调研文档 §3.7（L115-L120，只描述 `render_dashboard`）；未发现 `ask_user` 相关描述。
- **差距等级**：P2（额外能力，保持即可）。
- **可选改进方向**：把 `ask_user` 视为固定模板 catalog 能力，纳入未来的能力握手；为选项数量/文本长度加提示或上限，避免生成过长按钮列表；继续用同一 `A2uiValidator` 校验模板输出。

#### D2. 动作回传的完整展示/持久化/回放体验
- **结论与影响**：当前动作链路不止“把动作发给模型”，还包含：`user_action` 用户消息落库（`messages.kind=user_action`、`messages.a2ui` 存动作 JSON）、生成中动作排队、同一画面首次提交后锁定只读、刷新后按 `action.context` 的 `@path` 绑定生成官方 `updateDataModel` 回填所选值、展示摘要优先用动作 `userMessage`；同时对动作 JSON 设 16 KB 上限。官方调研文档未描述这些细节，属当前额外能力，但引入了自定义协议约定（见 C6）。  
- **当前实现位置**：`frontend/agent/src/adapters/a2ui/action-send.ts:21-91`；`frontend/agent/src/adapters/a2ui/a2ui-mapping.ts:155-170`；`frontend/agent/src/adapters/a2ui/session-a2ui.ts:110-124,162-179`；`frontend/agent/src/features/thread/parts/A2uiSurfacePart.tsx:84-90,122-144`；`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiActionInput.java:29,61-72`；`backend/agent/webagent/src/main/java/com/dzc/webagent/chat/SessionService.java:156-171`；`backend/agent/webagent/src/main/resources/schema.sql:30,32,88`。
- **官方文档/示例位置**：调研文档 §4.4（L165-L169，仅描述 `A2uiSurfacePanel` 来源信息）；未给出动作回传/持久化/回填规范。
- **差距等级**：P2（额外能力，建议补充契约文档与测试）。
- **可选改进方向**：为 `a2uiAction`、`user_action` 消息、`updateDataModel` 回填维护一份协议文档和端到端测试；考虑把“客户端展示文本”与服务端摘要的信任边界写清（当前 `ChatService.java:114` 优先使用客户端带回的 `question` 作为 `user_action.content`）。

#### D3. 渲染器错误状态、防御性过滤与自定义皮肤
- **结论与影响**：当前前端会忽略缺 `toolCallId`/`toolName`/`surfaceId`/`operations` 的快照；同一 surfaceId 已存在时跳过重复创建；`MessageProcessor` 的 `errorHandler` 记录错误并在 `A2uiSurfacePart` 显示“未能显示”；`A2uiMarkdown` 接入项目 Markdown 样式；`a2ui.css` 对官方基础组件做令牌化皮肤。官方示例只说明右侧面板展示来源信息，实际渲染交给 CopilotKit renderer，未描述这些边界处理。  
- **当前实现位置**：`frontend/agent/src/adapters/a2ui/session-a2ui.ts:91-104,130-146`；`frontend/agent/src/adapters/a2ui/a2ui-mapping.ts:211-233`；`frontend/agent/src/features/thread/parts/A2uiSurfacePart.tsx:18-56,108-144`；`frontend/agent/src/app/theme/a2ui.css:1-120`。
- **官方文档/示例位置**：调研文档 §4.4（L165-L169）；未描述错误态/重复 surface/样式皮肤。
- **差距等级**：P2（额外能力）。
- **可选改进方向**：保留防御式处理；把渲染器错误码/错误文案映射成用户可理解的提示；对快照结构校验与后端契约做共享测试，避免仅靠前端丢弃。

#### D4. 工具描述自动生成 + UAX #31 组件 id 预检 + schema 逐字节测试
- **结论与影响**：`A2uiCatalog.renderToolDescription()` 从 `catalog.json` 的 `instructions` 与组件属性生成签名清单（枚举值直接列出），并内嵌最小示例；示例常量本身也被测试拿去跑官方校验器，防止“教给模型的示例”与“校验器规则”脱节。`A2uiValidator` 额外用 joni 检查组件 id 符合 UAX #31 标识符，提前拦截渲染器会拒绝的 kebab-case id。官方示例有类似 `grammar` 提示词生成和结构校验，但当前实现对官方 1.0 schema 的“描述-校验一致性”做了更强的自动化测试。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiCatalog.java:107-138,141-202`；`backend/agent/webagent/src/test/java/com/dzc/webagent/a2ui/A2uiCatalogTest.java:31-67`；`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiValidator.java:169-197`；`frontend/agent/src/adapters/a2ui/schema-parity.test.ts:16-28`。
- **官方文档/示例位置**：调研文档 §3.1（L65-L66）、§3.4（L88-L91）、§3.5（L101-L107）。
- **差距等级**：P2（额外能力）。
- **可选改进方向**：保持“示例可过校验”的测试约束；补充对新增组件签名的快照测试，避免官方 schema 升级时工具描述出现大段漂移；考虑把 id 规则说明同步到工具描述/错误文案。

#### D5. 历史回放与旧数据兼容
- **结论与影响**：当前把每轮成功的画面记录（`toolCallId`/`toolName`/`surfaceId`/`operations`）随 assistant 消息落库；刷新时 `useSessionRuntime` 先 `sessionA2ui.replay(...)` 把画面记录喂给渲染器，再把 `user_action` 行还原为已提交状态与数据回填；老会话没有 `tool_calls` 时还能从 `messages.a2ui` 合成占位工具调用。官方示例文档只展示共享状态中的 `a2ui` 元数据与 `A2uiSurfacePanel`，未描述落库/刷新回放的完整链路。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:346-358`；`backend/agent/webagent/src/main/java/com/dzc/webagent/chat/SessionService.java:173-208`；`backend/agent/webagent/src/main/resources/schema.sql:32,88`；`frontend/agent/src/adapters/runtime/use-session-runtime.ts:54-75`；`frontend/agent/src/adapters/a2ui/session-a2ui.ts:162-179`；`frontend/agent/src/adapters/agui/history-to-agui.ts:14-15,57-67`。
- **官方文档/示例位置**：调研文档 §3.8（L124-L128）、§4.4（L167-L169）。
- **差距等级**：P2（额外能力）。
- **可选改进方向**：保持落库格式版本字段（当前记录无 schemaVersion，未来迁移需兼容）；对 `operations` 中的 `@path` 绑定与回填逻辑补回归测试；老数据占位逻辑可设定弃用时间窗口。

#### D6. 单次运行支持多个独立 surface（每个 A2UI 工具调用一个）
- **结论与影响**：`A2uiRunEvents` 的 `records` 是列表，每个成功的 `ask_user`/`render_a2ui` 工具调用各生成一个 `createSurface` 和独立 `surfaceId`；前端按 `toolCallId` 存多张画面记录并分别挂载在对应工具调用位置，`MessageProcessor` 持有多个 surface。官方调研文档只描述 `WorkbenchState.recordA2uiSurface` 与“最近一次 surface”面板，是否支持同轮多 surface 需人工确认（文档未展开）。当前多 surface 能力是额外行为，但需要注意生命周期/内存与界面密度。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiRunEvents.java:33,39-42,102-108`；`frontend/agent/src/adapters/a2ui/a2ui-mapping.ts:19-25,80-103`；`frontend/agent/src/adapters/a2ui/session-a2ui.ts:73-82,130-146`；`frontend/agent/src/adapters/agui/history-to-agui.ts:57-67`。
- **官方文档/示例位置**：调研文档 §3.8（L124-L128）、§4.4（L167-L169）。
- **差距等级**：P2。
- **可选改进方向**：若需要多 surface，明确同轮多画面的排序、最大数量与回收策略；若产品只期望单最近画面，可在后端限制每轮成功画面数或前端仅展示最新并回收旧渲染器 surface。

### 2.5 官方示例自身的局限或未标准化之处

#### E1. 官方示例是示例级实现，不是框架级 A2UI 协议扩展
- **结论与影响**：调研文档明确 v2.0.5 没有独立 `agentscope-extensions-a2ui` 模块，也没有 A2UI 协议文档；A2UI 仅存在于 `agentscope-copilotkit` 示例及架构博客概念讨论中。因此“官方示例”不是稳定框架契约，参考其代码或复制其包属于应用层实现。当前实现自行建立 A2UI 1.0 模块，无法依赖官方 starter/协议兼容层。  
- **当前实现位置**：`../../backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui`（自建包）；`backend/agent/webagent/src/main/resources/a2ui/_来源与说明.md:1-15`。
- **官方文档/示例位置**：调研文档 §0（L10-L15）、§7.1（L205）。
- **差距等级**：P2（信息性/架构背景）。
- **可选改进方向**：把当前 A2UI 包视为本项目自有模块，明确版本演进负责人和兼容性策略；若上游未来提供标准 A2UI 扩展，再评估迁移。

#### E2. 官方示例固定 catalogId 与固定组件名耦合
- **结论与影响**：官方示例后端 `WorkbenchCatalog.CATALOG_ID = "agentscope.io:workbench"` 与前端 `WORKBENCH_CATALOG_ID` 硬编码对齐，新增/删除组件必须同时改两边；官方文档也将其列为注意事项。当前实现改为官方基础目录 + 逐字节 schema 测试，避免了一部分手工漂移，但仍存在“固定 catalogId + 固定组件集合”的耦合（没有运行时握手，见 B3）。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiCatalog.java:25,35-44`；`frontend/agent/src/adapters/a2ui/session-a2ui.ts:83-85`；`frontend/agent/src/adapters/a2ui/schema-parity.test.ts:16-28`。
- **官方文档/示例位置**：调研文档 §3.1（L59-L66）、§4.2（L153-L157）、§7.2（L206）。
- **差距等级**：P2。
- **可选改进方向**：保留 schema 一致性测试，并逐步引入 B3 的客户端能力上报，把“固定耦合”降级为可验证的运行时约定。

#### E3. `a2ui-inline-catalog` 能力握手是示例自定义约定
- **结论与影响**：官方示例用 AG-UI `context` 的 `description: "a2ui-inline-catalog"` 传递 `{ catalogId, components }`，后端 `WorkbenchEventMiddleware` 读取并写入 `WorkbenchState.clientComponents`。该 description/value 形状并非 A2UI 规范本身，也不是所有 AG-UI 客户端都会实现；官方文档同时说明“如果前端不上报，后端默认宣传全部服务端 catalog 组件”。当前未实现握手，不能直接假设第三方客户端具备该约定。  
- **当前实现位置**：检索范围 `../../frontend/agent/src`、`backend/agent/webagent/src/main`，未发现 `a2ui-inline-catalog`/`clientComponents`/`useAgentContext` 相关实现。
- **官方文档/示例位置**：调研文档 §3.9（L134-L138）、§4.3（L159-L163）、§7.3（L207）。
- **差距等级**：P2（官方示例自身约定）。
- **可选改进方向**：若采用该握手，需把它作为本项目 AG-UI 传输约定明确文档化，并保留“缺省宣传全部组件”的向后兼容分支；同时为 context 字段做大小/结构校验。

#### E4. 官方 A2UI 模型客户端只有 DashScope 实现，且注释与实现不一致
- **结论与影响**：调研文档指出 `A2uiComposer` 注释提到 “Gemini first, DashScope second”，但 v2.0.5 只有 `DashScopeA2uiModelClient` 实现和 `A2uiFallbackSurface` 兜底，没有 Gemini 客户端。这说明官方示例的多模型回退在实际代码中并不完整；其模型链路的可靠性仍依赖单一 DashScope 客户端和兜底。当前实现是主 Agent 单一 OpenAI 模型直接生成，亦有类似的“单模型依赖”问题，但没有官方式兜底。  
- **当前实现位置**：`backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:67-75`；`backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/RenderA2uiTool.java:25-43`。
- **官方文档/示例位置**：调研文档 §3.3（L80-L84）。
- **差距等级**：P2（官方示例局限）。
- **可选改进方向**：不要把官方示例的“多模型回退”当成已具备能力；如采用 composer 设计，明确实际启用的模型提供方与失败降级策略，并以配置/测试覆盖。

#### E5. 官方示例基于 A2UI v0.9，未覆盖当前 A2UI 1.0 的若干能力
- **结论与影响**：官方示例的 `createSurface` / `updateDataModel` / `updateComponents` 与 `version="v0.9"` 是 v0.9 形态；当前实现基于 A2UI 1.0 官方 schema（内联 components/dataModel、`updateComponents`/`updateDataModel`/`deleteSurface` 消息定义、函数与校验规则等）。官方示例不能作为 A2UI 1.0 的完整参考，尤其无法覆盖 1.0 的 `@path` 绑定、`ChildList` 模板、`Modal`、`Checkbox`/`ChoicePicker` 等基础组件以及 1.0 的 `callRendererFunction`/`agentFunctionResponse` 消息。  
- **当前实现位置**：`backend/agent/webagent/src/main/resources/a2ui/agent_to_renderer.json:1-220`；`backend/agent/webagent/src/main/resources/a2ui/catalog.json:4,9-...`；`backend/agent/webagent/src/main/resources/a2ui/common_types.json:1-391`。
- **官方文档/示例位置**：调研文档 §0（L11-L15）、§3.1（L60-L66）、§3.5（L101-L107）、§7.1（L205）。
- **差距等级**：P2（参考材料局限）。
- **可选改进方向**：以官方 A2UI 1.0 schema 与 `@a2ui/web_core` 为主要规范来源，补充自己的组件示例/回归用例；如需参考官方示例的提示词/兜底模式，只借鉴结构，不复制 v0.9 字段。

#### E6. 官方 `render_dashboard` 与 action 细节绑定工作台示例，调研文档未完整覆盖
- **结论与影响**：官方 `render_dashboard(intent)` 依赖 `workbench.snapshot()`（指标、计划任务、权限审计等）与 `getClientComponents()`；`A2uiFallbackSurface` 也直接根据工作台状态拼装 `MetricTile`/`TimelineStep`/`ApprovalCallout` 等自定义组件。该示例很难直接复用到通用助手。同时调研文档对动作回传（前端点击 Button 后如何回传、后端如何消费）只描述了概念，未给出实现细节，导致无法用该文档核对当前自定义 action 链路的等价性。  
- **当前实现位置**：当前通用实现无工作台状态快照/自定义组件；`RenderA2uiTool.java:25-43`、`A2uiCatalog.java:111-138`；动作链路见 C6/D2。
- **官方文档/示例位置**：调研文档 §3.6（L111-L113）、§3.7（L117-L120）、§4.4（L165-L169）、§6（L197-L201）。
- **差距等级**：P2（官方示例局限/未覆盖）。
- **可选改进方向**：若需要“意图 → 结构化画面”的可靠性，可参考其 composer/fallback 模式，但用当前业务上下文重新设计；动作回传方面应建立本项目自己的协议文档与端到端测试，并标注“官方调研文档未覆盖”。

## 3. 特别核查矩阵

| 核查项 | 对应条目 | 结论摘要 | 等级 |
|---|---|---|---|
| Wire version | C1 | 当前 `"1.0"`，官方示例 `"v0.9"`；不可直接互通 | P1（互通目标下 P0） |
| 消息类型与字段命名 | C1、C5、B4、C10、C12 | 当前仅 `createSurface`（内联 components/dataModel）；字段 `surfaceId/catalogId/components/dataModel`；`a2ui_operations`/`a2ui-surface` 键已对齐；无 update/delete；前端兼容平铺 action 而后端不接受 | P1/P2 |
| catalogId、组件白名单与前后端一致性 | C3、B5、B3、A5 | 当前官方基础 catalog URL + 18 组件；官方自定义 `agentscope.io:workbench` + 8+5；前端静态同源，缺运行时握手和自定义组件 | P2（需领域组件时 P1） |
| Schema 校验与错误处理 | C9、B1、C8、A4 | 官方 1.0 schema 逐字节一致；只校验 createSurface；缺 Modal.trigger/动态 ChildList.componentId 引用检查；失败无兜底且前端可静默无画面 | P1 |
| 数据模型绑定与 action 回传 | A3、C6、D2、C10 | `@path` 绑定与 `action.event` 标准；ask_user 模板绑定 `/answer`；action 回传为自定义 `forwardedProps.a2uiAction` + `user_action` 落库 + 回放 `updateDataModel`；官方调研文档未覆盖 action 细节 | P2 |
| surfaceId 生命周期 / 多 surface | C4、C5、B4、D6 | 后端每工具调用生成一个确定性 `a2ui-<sha256>` surface；支持单轮多工具多 surface；无 update/delete/清理；前端重复 surface 跳过 | P2 |
| AG-UI 事件流承载 | A1、C5、C12 | `ACTIVITY_SNAPSHOT(activityType="a2ui-surface")` + `content.a2ui_operations` 对齐；content 元数据/ messageId 不同；当前直接插帧，官方经 CustomEvent 转换 | P2 |
| 能力握手 | B3、E3 | 当前未实现 `a2ui-inline-catalog` context 上报/读取；后端固定宣传全部基础组件；官方约定本身为示例自定义 | P1 |
| 模型生成失败兜底 | B1、B2、C8、E4 | 当前无确定性 fallback、无 composer/多模型回退；失败只给模型错误并依赖重试；官方有 fallback 但仅 DashScope 实现 | P1 |
| 安全边界（不执行任意代码） | A3、D3、§4 | 仅声明式 JSON + 本地受信组件，后端 schema 校验，未发现任意代码执行；动作/URL/catalog 函数需人工确认残余风险 | P2（原则对齐） |
| 与标准 A2UI 规范差异 | C1、C9、C6、C10、E5 | 当前以 A2UI 1.0 官方 schema 为准，但只实现 createSurface 子集和自定义 action 传输；与官方示例 v0.9 不是同一版本/消息集 | P1/P2 |

## 4. 按优先级排序的改进清单（只给方案，不改代码）

### P1（优先处理）

1. **确定并锁定线协议目标（C1）**  
   先明确产品是继续以 A2UI 1.0 为准，还是要求与官方 v0.9 示例/CopilotKit 渲染器互通。若继续 1.0：在文档与契约测试中固定 `version: "1.0"`、内联 `createSurface` 的边界，并清理对官方示例字段/行为的错误假设；若要互通：增加 v0.9 适配层（`createSurface` + `updateDataModel` + `updateComponents`，`version: "v0.9"`，catalogId 对齐），避免同一套渲染链路混用两种版本。

2. **补齐生成失败兜底与可见错误状态（B1、C8）**  
   为 `render_a2ui` 增加确定性兜底画面（错误提示卡/安全占位），或在工具已结束且无画面记录且有校验错误时由前端渲染明确的失败占位；兜底同样经过 `A2uiValidator`。同时把“工具进行中”和“工具结束无画面”区分清楚，避免用户误以为界面消失。

3. **加强校验器覆盖（C9）**  
   按消息类型分派校验：支持 `createSurface.components` 与 `updateComponents.components` 的组件检查；补齐 `Modal.trigger`、`ChildList` 对象形式 `componentId` 引用检查；如引入 update/delete 消息，增加 surfaceId 存在性与生命周期检查。同步补单测覆盖这些边界组件与错误文案。

4. **实现客户端能力握手（B3、E3）**  
   前端通过 AG-UI `context` 上报 `{description: "a2ui-inline-catalog", value: {catalogId, components}}`；后端读取并按清单裁剪工具描述、组件白名单和校验允许集合；未上报时保持默认全部基础组件。对 context 结构/大小做防御校验。

5. **评估生成架构与模型回退（B2、C2、C11）**  
   如果可靠性要求高，引入 composer/model client 抽象与独立 A2UI 模型配置/单轮隔离，按序尝试并回退；如果保留 `render_a2ui` 直接生成，至少增加工具级超时/重试/开关、组件数量限制与更明确的生成约束，并记录“主 Agent 直接生成”的设计取舍。

6. **补齐更新/删除消息与 surface 生命周期（B4、D6）**  
   若需要多轮迭代 UI，支持 composer 返回多条 A2UI 消息并校验每条消息；明确同一 `surfaceId` 的替换、更新、删除语义，以及前端表面回收策略。若产品只需要一次性画面，应在契约中明确，并保留 schema 扩展位。

### P2（后续优化）

7. **catalogId/组件目录对齐与自定义组件（C3、B5、C7）**  
   明确是否实现领域自定义组件；若需要，建立自定义 catalogId、后端组件 schema/签名、前端 `createCatalog` + Zod 契约及前后端一致性测试，并纳入能力握手。

8. **统一快照元数据契约（C5、C12）**  
   在 `ACTIVITY_SNAPSHOT.content` 补充 `surfaceId`/`catalogId` 等元数据（保持 `a2ui_operations` 唯一渲染入口），统一 `messageId` 规则，并补契约测试；考虑把画面产生抽成可复用领域事件，而非只在事件流包装器中直插。

9. **明确 surfaceId 生成策略（C4）**  
   在确定性派生与随机 UUID 之间做明确选择：若保留确定性，加入会话/运行维度或重复检测；若改用随机 UUID，确保事件流、落库、回放三处一致。

10. **标准化/文档化 action 回传（C6、D2、C10）**  
   输出当前 `a2uiAction`/`user_action`/`updateDataModel` 回填的协议文档与端到端测试；明确客户端展示文本与服务端摘要的信任边界；如要跨生态互通，增加标准 action envelope 适配层，避免后端 schema 与前端兼容范围分叉。

11. **补充 A2UI 配置与测试覆盖（B6、D1-D5）**  
   增加 `webagent.a2ui.*` 配置（模型、开关、重试、兜底、catalogId）；保持 `schema-parity`、`A2uiCatalogTest` 等测试；对 `ask_user` 模板、动作落库/回放、多 surface 场景补集成测试。

12. **安全边界复核（A3、D3）**  
   评审模型可控的 `Image/Video/AudioPlayer` URL、Markdown 链接、catalog 函数调用（如 `openUrl`）在浏览器端的策略；确认 `@a2ui/react`/`@a2ui/web_core` 的默认行为（如 URL 转换、外部资源加载、functionCall 执行范围）符合产品安全要求。该项未发现已知漏洞，但属于需要人工确认的残余边界。

## 5. 附：核查范围与未覆盖项

### 5.1 已核查范围

- 调研文档：`agentscope-java-v2.0.5-A2UI-官方示例.md`（全文 209 行）。
- 后端：
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui` 全部文件：`A2uiCatalog.java`、`A2uiValidator.java`、`A2uiSurfaces.java`、`A2uiRunEvents.java`、`RenderA2uiTool.java`、`AskUserTool.java`、`A2uiActionInput.java`。
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java`、`ChatController.java`、`SessionService.java`。
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java`。
  - `../../backend/agent/webagent/src/main/resources/application.yml`、`prompts/AGENTS.md`、`schema.sql`。
  - `../../backend/agent/webagent/src/main/resources/a2ui` 下 `agent_to_renderer.json`、`catalog.json`、`common_types.json`、`_来源与说明.md`。
  - 相关测试：`A2uiCatalogTest.java`、`A2uiValidatorTest.java`、`A2uiRunEventsTest.java`、`ChatServiceA2uiTest.java`。
- 前端：
  - `../../frontend/agent/package.json`。
  - `../../frontend/agent/src/adapters/a2ui` 全部文件：`a2ui-mapping.ts`、`session-a2ui.ts`、`session-a2ui-context.ts`、`action-send.ts`、`index.ts`、相关测试与 `schema-parity.test.ts`。
  - `../../frontend/agent/src/features/thread/parts/A2uiSurfacePart.tsx`、`frontend/agent/src/features/thread/SessionThread.tsx`、`frontend/agent/src/shared/constants/a2ui.ts`。
  - `../../frontend/agent/src/adapters/runtime/use-session-runtime.ts`、`frontend/agent/src/adapters/agui/history-to-agui.ts`、`tool-catalog.ts`、`turn-only-agent.ts`、`frontend/agent/src/app/theme/a2ui.css`、`frontend/agent/src/components/assistant-ui/LOCAL_CHANGES.md`。

### 5.2 未覆盖 / 需人工确认

- 未读取 `backend/agent/**/target/` 与 `../../frontend/agent/node_modules`、`dist/` 内部实现；未运行 Maven/Vitest 测试，未进行浏览器实机渲染或模型真实调用。
- 官方侧完全依据调研文档及其引用的 GitHub 链接章节，未另行拉取 `agentscope-java` v2.0.5 源码；因此官方示例中 `A2uiOperations` 各消息的精确字段名、action 回传细节、`WorkbenchState` 是否支持同轮多 surface 等，文档未展开处均标注为“未发现/需人工确认”。
- 未核查 A2A、MeetRoom、其他前端模块与 A2UI 的交互；未核查部署环境是否有外部代理/网关对 `ACTIVITY_SNAPSHOT` 的额外处理。
- 安全边界仅做代码级静态核查：未发现执行模型生成任意代码的路径；但模型可控 URL、Markdown、`functionCall`/`openUrl`、`@a2ui/react` 与 `@a2ui/web_core` 内部渲染细节未做完整安全审计，建议人工确认。
- 未核查 `../../frontend/agent` 锁文件与 `@a2ui/web_core` 内部 `MessageProcessor`/basicCatalog 的具体实现行为（仅确认版本与 schema 文件逐字节一致）。
