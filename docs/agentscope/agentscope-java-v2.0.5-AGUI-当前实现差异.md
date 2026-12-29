# AgentScope Java v2.0.5 — AG-UI 当前实现差异报告

> **状态（2026-12-29）：改进清单已逐项决策，除本标记外全部维持现状不做。**
> D1 HITL interrupt/`resume[]`：暂不处理——当前 ask_user 两轮制（答案作为新用户消息回下一轮）覆盖现有需求，
> 挂起链路未被任何工具触发；将来启用官方式“批准后自动执行”审批时再补闭环。
> D2 `role:"tool"` 消息续跑放行：暂不处理，随 D1 绑定。
> D3 多 Agent 路由：不做——单 Agent 产品，`agentId` 显式忽略；仅 `POST /api/agui` 一个端点，
> 外部标准 AG-UI 客户端不能照搬官方 `/agui/run` 地址与 Cookie 鉴权接入。
> D4 Token Usage / STATE：都不做——前端无用量展示需求，不开启 `emitTokenUsage`；
> STATE 事件为 agentscope-extensions-agui 2.0.5 上游未实现（`emit-state-events` 开关无调用点），非本仓库缺陷。
> D5 AG-UI 参数配置化：暂不处理，等出现真实部署期调参需求再做。
> D6 官方扩展点（`AgentEventConverter`/`AguiEventEnricher`/`AguiRequestBodyParser` Bean）：暂不处理，按需再加。
> D7 断线重连 / connect 回放：暂不处理——“断连即中断 + 已生成部分经 REST 回放”是有意设计。
> D8 决策标记：即本块。以下正文为决策前快照，行号与结论可能已漂移。

> 复核基准：调研文档 `agentscope-java-v2.0.5-AGUI-官方示例.md`（对应 agentscope-java tag `v2.0.5`、commit `5df96ea7262e9d2e50953cdb1ac01061ff6e6002`）。
> 复核对象：当前仓库 `backend/agent/webagent` 与 `frontend/agent` 的 AG-UI 实现；同时核对了本地 Maven 缓存中的 `agentscope-extensions-agui:2.0.5` 与 `agentscope-harness/core:2.0.5` 源码、前端 `node_modules` 中的 `@ag-ui/client@1.0.5`、`@assistant-ui/react-ag-ui@0.1.14` 源码。
> 方法：静态阅读与逐项对照，未修改业务代码、配置或其他文档，未执行 `git commit`，未运行集成测试或端到端联调；`target/` 目录已忽略。

## 1. 摘要结论表

| 编号 | 主题 | 结论 | 差距等级 |
| --- | --- | --- | --- |
| 1 | 依赖与协议库版本 | 使用 `agentscope-extensions-agui:2.0.5` 官方适配器，版本与调研对象一致；使用 `HarnessAgent`、OpenAI 兼容模型、Spring MVC，而非官方示例的 `ReActAgent`、DashScope、WebFlux。 | P2（已对齐核心适配器，技术栈差异） |
| 2 | 启动与端点路径 | 官方暴露 `POST /agui/run`、`POST /agui/run/{agentId}`；当前自建 `POST /api/agui`，并额外提供 `POST /api/sessions/{id}/stop`。 | P2（兼容性/行为差异） |
| 3 | Starter 与自动装配 | 当前有意不使用 `agentscope-agui-spring-boot-starter`，以保留 404/409、同会话并发闸门、消息落库与登录鉴权语义。 | P2（有意行为差异） |
| 4 | 请求体 `RunAgentInput` | 直接使用官方模型与 `AguiRequestBodyParser`；`@ag-ui/client 1.0.5` 发送的 `protocolVersion`、完整字段形态有集成测试覆盖。 | P2（已对齐） |
| 5 | 响应格式与错误处理 | SSE 每帧为标准 AG-UI 事件 JSON（`data: {...}`）；但 401/404/400/409 等错误在起流前以 JSON 信封返回，官方 starter 则倾向流内 `RUN_ERROR`。 | P2（行为差异，有意设计） |
| 6 | `threadId`/`runId`/`agentId` 路由 | `threadId = 会话 UUID`，强校验归属（404）；`runId` 贯穿事件与追踪；只有单个 `HarnessAgent`，`agentId` 解析后实际被忽略。 | P2（缺失多 Agent 路由） |
| 7 | 文本/思考/工具/RAW/CUSTOM 映射 | 由官方适配器完成，`enableReasoning=true` 打开思考事件；工具调用参数/结果、RAW、CUSTOM 均已覆盖。 | P2（已对齐） |
| 8 | STATE 事件 | `emit-state-events` 配置项在 `agentscope-extensions-agui:2.0.5` 中未发现使用点，当前运行流不会产生 `STATE_SNAPSHOT/STATE_DELTA`；前端运行时支持接收，但当前无状态闭环。 | P2（缺失/文档与源码不一致） |
| 9 | Token Usage | 当前未开启 `emitTokenUsage`（默认 false），不会产生 `CUSTOM name=token_usage`；官方示例显式开启。 | P2（缺失） |
| 10 | `ACTIVITY_*` 与 A2UI | 当前额外实现 `ACTIVITY_SNAPSHOT` 插入、A2UI 画面渲染与动作回传（`forwardedProps`）；调研文档映射表未列 ACTIVITY，属于当前额外能力。 | P2（额外能力） |
| 11 | 错误终态互斥 | `RUN_ERROR` 与 `RUN_FINISHED` 互斥，默认不补 `RUN_FINISHED`；测试明确断言。 | P2（已对齐，无差距） |
| 12 | HITL interrupt / `resume[]` | 后端经官方 processor 接入了 `resume[]` 解析与恢复协议，但当前没有端到端使用、没有中断/恢复测试，前端自定义工具行也不渲染审批/恢复入口；`ask_user` 是普通工具卡片而非 interrupt。 | P1（重要闭环缺失） |
| 13 | 前端工具与工具结果续跑 | 当前前端只注册 `type: 'backend'` 展示工具，未声明任何前端工具；且后端 `ChatService` 会把“仅有 `role:"tool"` 结果、无用户文本”的续跑请求判为 400。 | P1（官方示例典型 HITL 形态不可用） |
| 14 | Server-side memory | 恒定启用服务端记忆（`hasMemory=true`），会话上下文由 AgentScope 按 `(userId, sessionId)` 保存；但没有 starter 的 `max-thread-sessions`/`session-timeout-minutes` 等价治理。 | P2（行为差异） |
| 15 | 自定义 Converter / Enricher | 当前未注册任何 `AgentEventConverter`/`AguiEventEnricher`；A2UI 用自写 Flux operator，A2A 进度用默认 `CustomEvent → CUSTOM` 转换，没有 `timestamp`/`rawEvent` 增强。 | P2（扩展能力未启用） |
| 16 | 前端客户端与线程/回放接口 | 使用 `@assistant-ui/react-ag-ui` + `@ag-ui/client 1.0.5` 直连 `/api/agui`；官方全栈示例使用 CopilotKit v2 Runtime（含 thread/connect/stop 多路由）；当前用 REST `/api/sessions/{id}/messages` 做历史回放。 | P2（实现路线差异） |
| 17 | 当前实现额外能力 | 登录态鉴权、会话归属校验、同会话 409 闸门、断连即中断、优雅停机、消息/工具/块/A2UI 落库、A2A 与子 Agent 事件翻译、OTel/Studio/指标中间件。 | P2（额外能力） |
| 18 | 文档与源码不一致/标准局限 | `emitStateEvents`、`getRunTimeout()` 在 extension 2.0.5 源码中无调用点（starter 2.0.5 未在本地缓存，需人工确认）；resume 仅把 `reason=tool_call` 的中断传给 adapter；官方示例的 HITL 演示本身用前端工具结果消息而非 `resume[]`。 | P2（需人工确认/说明性） |

## 2. 逐项差异

### 2.1 接入方式、依赖与配置

#### 2.1.1 依赖组合与版本

- **结论与影响**：核心 AG-UI 适配依赖与调研对象同为 `2.0.5`，协议解析与事件映射走官方代码；但 Agent 类型（`HarnessAgent`）、模型（OpenAI 兼容端点）、Web 栈（Spring MVC + Flux 桥接）与官方独立示例（`ReActAgent` + DashScope + WebFlux）不同。差异主要影响示例配置直接照搬程度，不影响 AG-UI 协议层能力。
- **当前实现引用位置**：
  - `backend/agent/pom.xml:30`：`<agentscope.version>2.0.5</agentscope.version>`。
  - `backend/agent/webagent/pom.xml:112-136`：引入 `agentscope-harness`、`agentscope-extensions-model-openai`、`agentscope-extensions-agui`；`123-129` 行注释明确说明“不用 `agentscope-agui-spring-boot-starter`：它的自动端点把错误都放进流内，挂不上 404/409、并发闸门与消息落库”。
  - `backend/agent/webagent/pom.xml:17-21`：`spring-boot-starter-web`（MVC），通过返回 `Flux<ServerSentEvent<String>>` 由 Spring MVC 桥接为 SSE。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:66-75`：`OpenAIChatModel` 装配（流式开启）。
- **官方文档/标准引用位置**：调研文档 §2（`17-28` 行）及 §3.1（`30-36` 行）；官方独立示例依赖为 `agentscope-core`、`agentscope-extensions-model-dashscope`、`agentscope-extensions-agui`、`agentscope-agui-spring-boot-starter`、`spring-boot-starter-webflux`。
- **差距等级**：P2。
- **可选改进方向**：保持当前技术栈即可；如希望直接复用官方示例配置，可额外提供 `ReActAgent`/DashScope 的可选 profile，或在文档中明确“只对齐协议与适配器，不保证 Agent/Web 栈逐项一致”。

#### 2.1.2 Starter 与手工装配（自动装配能力差异）

- **结论与影响**：当前未引入 starter，因此不具备官方 starter 的自动 Bean 收集（`AgentEventConverter`、`AguiEventEnricher`、`AguiRuntimeContextResolver`、`AguiAgentAdapterFactory`）、Agent Bean 自动扫描注册（默认 Bean 名 / `@AguiAgentId`）、`AguiProperties` 绑定和 MVC/WebFlux 自动端点；换来的是自定义 HTTP 状态码、鉴权、并发闸门和落库。若后续需要接入官方 starter 的扩展生态，需要自行补齐或回到 starter。
- **当前实现引用位置**：
  - `backend/agent/webagent/pom.xml:123-129`：有意不引 starter。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:183-219`：手工声明 `AguiAdapterConfig`、`AguiRequestProcessor`、`AgentResolver` 与 `runtimeContextResolver`。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatController.java:44-57`：手工暴露 `POST /api/agui`，使用 `new AguiRequestBodyParser()`。
  - `../../backend/agent/webagent/src/main/resources/application.yml`：全文件未发现 `agentscope.agui.*` 配置块（检索范围：该 yml 全部 129 行）。
- **官方文档/标准引用位置**：调研文档 §3.2（`38-50` 行，`AguiAgentRegistryCustomizer` 与 Bean 自动注册）、§3.3（`52-61` 行，Bean 收集与 `@Order`）、§3.4（`63-81` 行，`AguiProperties` 全量配置）、§3.5（`83-90` 行，自动端点）。
- **差距等级**：P2（有意行为差异）。
- **可选改进方向**：继续自建端点时，可在 `AgentConfig` 中按需补齐官方扩展点（见 2.6）；若未来引入 starter，可保留当前 Controller 作为前置校验层，或把 404/409 语义移到控制器与异常处理层统一实现。

#### 2.1.3 配置项覆盖度

- **结论与影响**：当前只以代码设置了 `enableReasoning(true)`；官方示例配置文件中的 `path-prefix`、`cors-enabled`、`run-timeout`、`emit-state-events`、`emit-tool-call-args`、`emit-token-usage`、`default-agent-id`、`agent-id-header`、`enable-path-routing`、`server-side-memory`、`max-thread-sessions`、`session-timeout-minutes`、`enable-reasoning` 均未以 Spring 属性暴露。部署环境无法通过 yml 调整 AG-UI 行为；修改需改 Java 代码并重启。
- **当前实现引用位置**：
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:183-192`：仅 `.enableReasoning(true)`，其余沿用 `AguiAdapterConfig.Builder` 默认值。
  - `../../backend/agent/webagent/src/main/resources/application.yml`：未发现 `agentscope.agui` 或 `webagent.agui` 配置；CORS 在 `webagent.cors.allowed-origins`（`94-98` 行），Sa-Token 在 `114-128` 行。
- **官方文档/标准引用位置**：调研文档 §3.4（`63-81` 行）及 `AguiProperties.java#L39-L140` 链接。
- **差距等级**：P2。
- **可选改进方向**：新增 `webagent.agui.*` 或 `agentscope.agui.*` 配置前缀，绑定到 `AguiAdapterConfig`（`emitTokenUsage`、`emitToolCallArgs`、`emitStateEvents`、`runTimeout` 等）和自定义控制器配置（路径/超时/开关），便于部署期调整。

### 2.2 接口路径、请求/响应格式与路由

#### 2.2.1 端点路径、端口与鉴权

- **结论与影响**：官方示例入口为 `POST /agui/run`（以及开启路径路由时的 `POST /agui/run/{agentId}`），默认端口 `8080`，示例未做鉴权；当前为 `POST /api/agui`（端口 `18080`），由 Sa-Token 拦截 `/api/**`，要求登录态 Cookie/请求头，且 `threadId` 必须是当前用户已存在会话的 UUID，否则 404。外部标准 AG-UI 客户端不能直接照搬官方地址与认证方式；`AguiClient('/agui/run')` 式集成需要适配路径与登录鉴权。
- **当前实现引用位置**：
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatController.java:49-57`：`@PostMapping(value = "/api/agui", ...)`。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatController.java:59-63`：`POST /api/sessions/{id}/stop`。
  - `backend/agent/webagent/src/main/resources/application.yml:1-3`：端口 18080。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/config/SaTokenConfig.java:43-48`：`/api/**` 登录拦截。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/config/CorsConfig.java:33-43`：跨域仅注册 `/api/**`，允许 Cookie 与指定来源。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:91-92`：`threadId` 即会话 ID，并调用 `sessionService.owned(userId, sessionId)` 做归属校验。
- **官方文档/标准引用位置**：调研文档 §3.1（`30-36` 行）、§3.5（`83-90` 行）、§4.1（`97` 行 `new AguiClient('/agui/run')`）。
- **差距等级**：P2（兼容性/行为差异）。
- **可选改进方向**：如需要兼容标准客户端，可增加可配置的 `/agui/run` 别名或前缀配置；若不改路径，在 OpenAPI/接入文档中明确当前端点、Cookie 鉴权、`threadId` 需先建会话的约束。

#### 2.2.2 请求体 `RunAgentInput` 兼容性

- **结论与影响**：请求体直接交给官方 `AguiRequestBodyParser` 解析为 `RunAgentInput`，避免 Spring Boot 4 的 Jackson 3 与 AG-UI 模型 Jackson 2 注解冲突；`@ag-ui/client 1.0.5` 实际发送的完整字段（含 `tools: []`、`context: []`、`state: {}`、`forwardedProps: {}`、`protocolVersion: "1.0"`）已有集成测试，兼容性已对齐。当前对 `messages` 的业务校验额外要求“用户文本非空或带 `resume` 或 A2UI 动作”，见 2.4.2。
- **当前实现引用位置**：
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatController.java:24`, `44-57`：使用官方 `AguiRequestBodyParser`。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:95-103`：A2UI 动作提取与空消息校验。
  - `backend/agent/webagent/src/test/java/com/dzc/webagent/AguiChatEndpointTest.java:81-111`：`acceptsRunInputSentByOfficialTsClient`。
  - `frontend/agent/package.json:17-18`：`@ag-ui/client ^1.0.5`、`@ag-ui/core 1.0.5`。
- **官方文档/标准引用位置**：调研文档 §4.1（`99-109` 行，`RunAgentInput` 构造示例）、§6（`145-166` 行事件映射）；AG-UI 标准 `RunAgentInput` 由扩展包提供（本地源码 `agentscope-extensions-agui-2.0.5-sources.jar!/io/agentscope/core/agui/model/RunAgentInput.java`）。
- **差距等级**：P2（已对齐）。
- **可选改进方向**：可补充 `threadId`/`runId` 格式与最大长度校验、对 `protocolVersion` 不兼容版本的明确错误信息；当前已能容忍客户端附带字段，无需强改。

#### 2.2.3 响应格式与错误/并发行为

- **结论与影响**：正常流为标准 `text/event-stream;charset=UTF-8`，每帧 `data: {AG-UI 事件 JSON}`，没有自定义事件类型或额外包装；`RUN_ERROR`/`RUN_FINISHED` 互斥。行为差异在于：未登录、会话不存在/非本人、空消息、同会话并发等错误在起流前以 HTTP 401/404/400/409 + 统一 JSON 信封返回（`GlobalExceptionHandler` 直接写响应，不做内容协商），而不是官方 starter 那样返回 200 SSE 并在流内发 `RUN_ERROR`/`AGUI_INTERRUPT_CONTRACT_ERROR`。前端 `aguiFetch` 依赖非 2xx 转 `ApiError`，此差异是当前前端错误处理的基础，不应视为缺陷，但会影响外部按“全流内错误”实现的 AG-UI 客户端。
- **当前实现引用位置**：
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:183`：`ServerSentEvent.builder(JsonUtils.getJsonCodec().toJson(event)).build()`。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatController.java:50-57`：`produces = "text/event-stream;charset=UTF-8"`。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/exception/GlobalExceptionHandler.java:33-37`, `93-104`, `120-137`：错误信封、`JsonException`→400 `INVALID_RUN_INPUT`、`BizException`、客户端断开处理。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/exception/ErrorCode.java:16-28`：401/400/404/409/500 对应错误码。
  - `frontend/agent/src/shared/api/http.ts:71-87`, `106-107`：`apiFetch` 非 2xx 转 `ApiError`，`aguiFetch` 复用。
  - 测试：`AguiChatEndpointTest.java:40-79`, `114-144`；`ChatServiceTest.java:243-260`, `282-300`；`RequestValidationTest.java:46-65`。
- **官方文档/标准引用位置**：调研文档 §3.5（`83-90` 行，源码注释“它的自动端点把错误都放进流内”）、§8 注意事项 2（`183` 行，`RUN_ERROR` 与 `RUN_FINISHED` 互斥）。
- **差距等级**：P2（行为差异，有意设计）。
- **可选改进方向**：保持当前 HTTP 语义并在文档中固定契约；如要兼容外部标准客户端，可提供“流内错误”开关或在控制器层增加兼容模式，同时保留 401/404/409 供自有前端使用。

#### 2.2.4 `threadId` / `runId` / `agentId` 路由

- **结论与影响**：`threadId` 被当作会话 UUID，强归属校验并驱动 AgentScope 的 `RuntimeContext.sessionId`；`runId` 从输入透传到事件、日志与 OTel 属性，未做唯一性/幂等校验。`AguiRequestProcessor` 支持 path/header/`forwardedProps.agentId`/`defaultAgentId` 解析，但当前 Controller 未传 path/header，`AgentResolver` 对任何 `agentId`/`threadId` 都返回同一个 `HarnessAgent`，因此没有官方示例的多 Agent 路由（`/agui/run/{agentId}`、`X-Agent-Id`、`forwardedProps.agentId` 选择不同 Agent）。对当前单 Agent 产品是简化，对多 Agent/标准示例集成为缺失。
- **当前实现引用位置**：
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:89-92`、`134`、`265-270`：threadId 取会话 ID、runId 写入 span、通过 `AguiRuntimeContextRequest` 只带 `input` 与 `nativeRequest=userId`。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:199-218`：`AgentResolver.resolveAgent(...)` 恒返回 `agent`；`hasMemory` 恒 `true`。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatController.java:49-57`：单一路径，无 `{agentId}` 路径变量、无 `X-Agent-Id` 读取。
  - `backend/agent/webagent/src/test/java/com/dzc/webagent/ChatServiceTest.java:137-151`：事件带 threadId/runId、仅按 session 定位上下文。
- **官方文档/标准引用位置**：调研文档 §3.2（`40-49` 行，三种选 Agent 方式）、§3.5（`85-89` 行，路径路由端点）、§5（`137-141` 行，CopilotKit 多 Agent 路由）。
- **差距等级**：P2（当前单 Agent 设计下无功能故障，多 Agent 场景缺失）。
- **可选改进方向**：若需多 Agent，引入 `AguiAgentRegistry`/工厂并按 `agentId` 解析，暴露 `/agui/run/{agentId}` 与 `X-Agent-Id` 支持；若不支持，显式忽略并在文档声明“只支持单 Agent”，避免客户端误以为 `agentId` 生效。

### 2.3 SSE 事件类型与映射

#### 2.3.1 文本 / 思考 / 工具 / CUSTOM / RAW（已对齐）

- **结论与影响**：事件映射全部由 `agentscope-extensions-agui` 完成，当前未自写映射或私有帧：
  - `AgentStartEvent → RUN_STARTED`、`AgentEndEvent → RUN_FINISHED`；
  - 文本 `TEXT_MESSAGE_START/CONTENT/END`；
  - 思考 `REASONING_MESSAGE_START/CONTENT/END`（`enableReasoning(true)`）；
  - 工具 `TOOL_CALL_START/ARGS/END/RESULT`（`emitToolCallArgs` 默认 true）；
  - `CustomEvent → CUSTOM`（默认 `CustomAgentEventConverter` 保留原 name/value）；
  - 未映射事件 → `RAW`（默认 `RawAgentEventConverter`）；
  - 子 Agent 事件默认 `emitSubagentEventsAsNative=false`，以 `subagent.*` CUSTOM 输出，前端再翻译为 assistant-ui 子作用域事件。
  上述与官方映射表一致，且当前前端/测试覆盖了文本、思考、工具、子 Agent、A2A 进度等路径。
- **当前实现引用位置**：
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:183-192`：`enableReasoning(true)`；其余保持默认。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:141-183`：`processor.process(...).events()`，仅观察与序列化，不做事件映射。
  - `backend/agent/webagent/src/test/java/com/dzc/webagent/ChatServiceTest.java:115-180`（文本+思考顺序）、`360-405`（工具调用/结果落库）。
  - `backend/agent/webagent/src/test/java/com/dzc/webagent/ChatServiceA2uiTest.java:110-175`（工具调用 + 快照）。
  - 前端翻译：`frontend/agent/src/adapters/agui/subagent-events.ts:18-225`、`frontend/agent/src/adapters/agui/a2a-progress.ts:1-162`。
- **官方文档/标准引用位置**：调研文档 §6（`147-159` 行事件映射表）；`agentscope-extensions-agui-2.0.5-sources.jar` 中 `AgentEventConverterRegistry`、`CustomAgentEventConverter`、`SubagentEventConverter`、`TextBlockEventConverter`、`ThinkingBlockEventConverter`、`ToolCallEventConverter`、`ToolResultEventConverter`。
- **差距等级**：P2（已对齐，仅记录）。
- **可选改进方向**：保持由官方适配器负责映射；如需自定义事件名/字段，优先通过 `AguiAdapterConfig.eventConverters` 扩展（见 2.6.2），不要在 `ChatService` 加分支。

#### 2.3.2 STATE_SNAPSHOT / STATE_DELTA

- **结论与影响**：调研文档与官方示例配置出现 `emit-state-events: true`，但本地 `agentscope-extensions-agui:2.0.5` 源码中 `AguiAdapterConfig.isEmitStateEvents()` 与 `AguiStateConverter` 均未发现调用点（检索了该 jar 全部 `.java` 源文件），因此官方适配器当前不会产生 `STATE_SNAPSHOT/STATE_DELTA`。当前实现未开启或自建状态事件，AgentScope 侧也无相应状态事件输出；前端 `@assistant-ui/react-ag-ui` 的订阅器支持 `STATE_SNAPSHOT/STATE_DELTA`，但当前流中实际不会收到。结果是 AG-UI 状态同步能力在 2.0.5 扩展层可能未落地；需人工确认 starter 是否另有状态处理（本地未缓存 starter 2.0.5 源码）。
- **当前实现引用位置**：
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:183-192`：未设置 `emitStateEvents`（默认 true 但未产生事件）。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:141-183`：无 STATE 事件处理/生成。
  - `frontend/agent/node_modules/@assistant-ui/react-ag-ui/src/runtime/adapter/subscriber.ts:113-114`（依赖源码）：前端运行时可接收 STATE 事件。
- **官方文档/标准引用位置**：调研文档 §3.4（`70` 行 `emit-state-events: true`）、§6（`145-159` 行映射表未单列 STATE）；AG-UI 标准事件类型由 `@ag-ui/core` / 扩展包 `AguiEvent` 定义（本地源码 `AguiEvent.java:633-732`）。
- **差距等级**：P2（缺失/文档与源码不一致）。
- **可选改进方向**：若业务需要状态同步，需确认 2.0.5 是否有版本修复或自行在事件流中基于 AgentScope 状态生成 `STATE_SNAPSHOT/STATE_DELTA`（可做成 `AguiEventEnricher` 或在 `A2uiRunEvents` 同类 operator 中实现）；若不需要，建议在配置/文档中明确“2.0.5 下 STATE 事件不可用”，避免保留误导性的 `emit-state-events` 开关。

#### 2.3.3 Token Usage

- **结论与影响**：当前 `AguiAdapterConfig` 未调用 `emitTokenUsage(true)`，默认 false；`ModelCallUsageEventConverter` 只在开启且 `ModelCallEndEvent` 有 `usage` 时发 `CUSTOM name=token_usage`（value 含 delta/cumulative/modelCall）。因此当前 SSE 流没有 token 用量事件，前端也未消费该事件。官方示例配置显式 `emit-token-usage: true`。
- **当前实现引用位置**：
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:183-192`：只设置 `enableReasoning`，未开启 token usage。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:145-180`：未识别 `CUSTOM token_usage`（即使开启也不会持久化/展示）。
  - 前端：`frontend/agent/src/adapters/agui/*`、`../../frontend/agent/src/adapters/runtime/use-session-runtime.ts` 未发现 token_usage 处理。
- **官方文档/标准引用位置**：调研文档 §3.4（`72` 行 `emit-token-usage: true`）、§6（`158` 行 `token usage → CUSTOM(name=token_usage)`）。
- **差距等级**：P2。
- **可选改进方向**：开启 `emitTokenUsage(true)`，在前端增加 `CUSTOM token_usage` 解析（可显示本轮/累计用量），并加后端单元测试断言事件字段；如不希望暴露 token 用量，在文档中标记为有意关闭。

#### 2.3.4 `ACTIVITY_*` 与 A2UI 扩展

- **结论与影响**：当前在 `TOOL_CALL_END` 后自行插入 `ACTIVITY_SNAPSHOT`（`activityType=a2ui-surface`，`replace=true`，content 含 `toolCallId`/`toolName`/`a2ui_operations`），并把 A2UI 画面记录与工具调用一起落库；前端拦截该帧交给 `@a2ui/react` 渲染，用户动作经 `runConfig.custom.a2uiAction` 透传到 `forwardedProps.runConfig.a2uiAction`（同时兼容旧顶层键）。这超出调研文档 §6 的事件映射表，属于当前实现额外能力；使用标准 ACTIVITY 事件且与 A2UI 标准结构对齐，前端天然消费；未使用 `ACTIVITY_DELTA`（当前每次发完整快照）。
- **当前实现引用位置**：
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiRunEvents.java:45-63`, `102-108`：插入 `ActivitySnapshot`。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:124`, `141-145`：`transformDeferred(a2uiEvents::attach)`。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiActionInput.java:24-29`, `45-72`：从 `forwardedProps.a2uiAction` 或 `forwardedProps.runConfig.a2uiAction` 提取动作，限制 16KB，按不可信文本处理。
  - `frontend/agent/src/adapters/a2ui/a2ui-mapping.ts:15-16`, `216-234`：只认 `activityType==='a2ui-surface'` 的 `ACTIVITY_SNAPSHOT` 并拦截。
  - `frontend/agent/src/adapters/a2ui/action-send.ts:65-72`：动作经 `thread.append` 的 `runConfig.custom` 发送。
  - `backend/agent/webagent/src/test/java/com/dzc/webagent/a2ui/A2uiRunEventsTest.java:1-150`、`ChatServiceA2uiTest.java:110-175`, `225-345`。
- **官方文档/标准引用位置**：调研文档 §6（`145-159` 行未列 ACTIVITY，仅列文本/推理/工具/CUSTOM/RAW）；调研文档 §5（`130-143` 行提及 CopilotKit 示例含 A2UI，但未展开 activity 结构）；AG-UI 标准 `ActivitySnapshotEvent` 定义见 `@ag-ui/core`。
- **差距等级**：P2（额外能力）。
- **可选改进方向**：保持当前快照语义；若画面需要增量更新可评估 `ACTIVITY_DELTA`，或在文档中记录当前 A2UI 自定义协议（content 形状、surfaceId 规则）便于未来与官方 A2UI 集成对齐。

#### 2.3.5 错误终态互斥（已对齐）

- **结论与影响**：`AguiAdapterConfig` 默认 `emitRunFinishedAfterError=false`，当前未改成 true；出错时事件流只以 `RUN_ERROR` 收尾，不会补 `RUN_FINISHED`。后端测试明确覆盖该互斥，前端运行时也会把 `RUN_ERROR` 转成错误状态。与调研文档注意事项 2 一致。
- **当前实现引用位置**：
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:183-192`：未设置 `emitRunFinishedAfterError`（默认 false）。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:171-179`, `298-312`：识别 `RUN_ERROR` 并优先判为 `error`。
  - `backend/agent/webagent/src/test/java/com/dzc/webagent/ChatServiceTest.java:243-260`：断言 `[..., "RUN_ERROR"]` 且无 `RUN_FINISHED`。
- **官方文档/标准引用位置**：调研文档 §8 注意事项 2（`183` 行）；扩展源码 `AguiAdapterConfig.java:116-127`（默认 false 的说明）。
- **差距等级**：P2（已对齐，无差距）。
- **可选改进方向**：无需改动；如未来兼容旧客户端，只有显式配置开关时才开启 `emitRunFinishedAfterError`。

### 2.4 HITL、工具调用与前端工具

#### 2.4.1 服务端 interrupt / `resume[]` 支持现状

- **结论与影响**：
  - 协议层：`RunAgentInput` 官方模型含 `resume`；`ChatService` 允许“无用户文本但 `hasResume()`”的请求通过校验，原样传给官方 `AguiRequestProcessor`（内部 `AguiResumeCoordinator` 校验 interrupt 覆盖、track 未决中断、把 resume 中断写入 `RuntimeContext`）；`withInjectedAction` 也保留 `resume`。因此标准 `resume[]` 请求在协议解析与处理器调用链上已接入。
  - 业务层：当前 `ChatService` 的 `deriveStatus` 只把 `toolCallId` 对应 `ask_user` 的中断视为“等待用户回答”（COMPLETED），其余中断一律视为 `STOPPED`；如果启用权限确认/其他挂起工具，等待用户确认期间落库状态会被标成 `stopped`。
  - 应用层：`AskUserTool` 不是挂起工具（正常 `callAsync` 返回文本，卡片由 `A2uiRunEvents` 下发，答案作为下一条用户消息/动作回来），不使用 `resume[]`；当前所有工具权限状态见 2.4.2；仓库中没有 `resume[]` 的自动化测试（检索 `../../backend/agent/webagent/src/test` 未发现 resume 用例）；前端没有使用 `useAgUiInterrupts`/`useAgUiSubmitInterruptResponses` 或 `useAgUiSteerAway`，自定义 `ToolCallRow` 没有审批/拒绝入口。综合：官方 HITL resume 能力“后端协议半接入、前端/业务/测试未闭环”。
- **当前实现引用位置**：
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:95-103`：空消息判定放行 `turn.hasResume()`。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:141-142`, `255-259`：`withInjectedAction` 保留 `resume` 并传入 processor。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:171-175`, `290-317`：interrupt outcome 暂存与 `deriveStatus`/`isWaitingForUser`。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/AskUserTool.java:48-66`：普通工具返回，不抛挂起。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:199-218`：单例 processor 内部维护 resume coordinator。
  - 前端：`frontend/agent/src/features/thread/SessionThread.tsx:23-35`（仅后端展示工具）、`frontend/agent/src/components/assistant-ui/elements/tool-fallback.aui.tsx:691-900`（库自带审批 UI 但未被使用，因 `tools-components` 用 `ToolCallRow` 替换了 `ToolFallback`，见 `frontend/agent/src/features/thread/parts/thread-components.ts:11-19`）、`frontend/agent/src/features/thread/parts/ToolCallRow.tsx:30-156`（只渲染 `requires-action` 状态，没有 `resume`/`approve` 操作）。
  - 测试空缺：`backend/agent/webagent/src/test/java/com/dzc/webagent/ChatServiceTest.java:265-270` 仅注释“没有消息也没有 resume”；检索 `src/test` 未发现 `resume`/`AguiResume` 测试。
- **官方文档/标准引用位置**：调研文档 §4.3（`125-128` 行，服务端挂起推荐 `resume[]`）、§8 注意事项 4（`185` 行）；官方链接 `docs/v2/zh/integration/protocol/agui.md#L270-L346`。
- **差距等级**：P1（端到端闭环缺失；当前产品主流程使用 ask_user/A2UI，不直接触发，但一启用挂起工具即受影响）。
- **可选改进方向**：
  1. 明确是否需要服务端挂起 HITL：若需要，前端接入 `useAgUiInterrupts`/`useAgUiSubmitInterruptResponses`（或恢复库审批 seam），自定义 `ToolCallRow` 支持 `approval`/`interrupt` 按钮，并在历史回放中保留/恢复未决中断。
  2. 修正 `deriveStatus`：把“等待确认类中断”（可按 interrupt metadata 的 `agentscope.interruptKind=permission_confirm`、或工具挂起来源）与“用户停止”区分，避免等待审批被落库为 stopped。
  3. 补后端集成测试：构造 `RequireUserConfirmEvent`/`RunFinishedInterruptOutcome`，下一轮带 `resume[]`（resolved/cancelled、缺失/重复/未知 interruptId 等契约错误）验证恢复与 `AGUI_INTERRUPT_CONTRACT_ERROR`。
  4. 进程重启/多实例下 `AguiResumeCoordinator` 的 pending 状态只在单实例内存中，若未来部署多实例需持久化或粘性路由。

#### 2.4.2 前端工具与工具结果续跑（官方示例 HITL 形态）

- **结论与影响**：
  - 当前前端 `toolkit` 只注册 `ask_user`、`render_a2ui` 两个 `type: 'backend'` 工具，未声明任何前端工具；`@assistant-ui/react-ag-ui` 的 `buildRunInput` 会把 `context.tools` 转为 `RunAgentInput.tools`（依赖源码 `AgUiThreadController.ts:3198`），但当前没有前端工具可发送。后端适配器支持前端工具合并（默认 `ToolMergeMode.MERGE_EXTERNAL_PRIORITY`，同名外部工具优先），能力本身未被应用使用。
  - 官方独立示例的 HITL 演示采用“前端工具 `request_approval` + 用户批准/拒绝后把结果包装成 `role:"tool"` 消息并携带匹配 `toolCallId`，然后重新发起 run”。当前 `ChatService` 的 `userText(turn)` 只拼接 `user` 消息文本，空消息判定要求 `question != null || action != null || turn.hasResume()`；当客户端只回传 `role:"tool"` 消息（无新 user 消息、无 resume）时会返回 400 `EMPTY_MESSAGE`。官方扩展的 `AguiMessageConverter` 是支持 `role:"tool"` 消息转 `ToolResultBlock` 的（见扩展源码 `AguiMessageConverter.java:112-116`, `300-312`），说明限制来自当前 `ChatService` 校验而非协议层。结果是前端工具结果续跑链路不可用。
- **当前实现引用位置**：
  - `frontend/agent/src/features/thread/SessionThread.tsx:16-35`：toolkit 仅两个后端工具，`type: 'backend'`。
  - `frontend/agent/src/adapters/runtime/use-session-runtime.ts:25-47`：只创建 `TurnOnlyHttpAgent` 与事件中间件，无前端工具执行器。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:95-103`, `280-287`：`userText` 只收集 user 消息，空输入判 400。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:255-259`：动作运行会以单条注入消息替换客户端消息（与纯工具结果场景不重叠）。
  - 前端 `TurnOnlyHttpAgent`：`frontend/agent/src/adapters/agui/turn-only-agent.ts:6-23`，只发最后一条 assistant/reasoning 之后的消息（会保留 tool 消息，但会被后端 400 拒绝）。
- **官方文档/标准引用位置**：调研文档 §4.1（`97-98` 行前端工具 `request_approval`）、§4.3（`125-128` 行审批结果作为 `role:"tool"` 消息重新发起）、§8 注意事项 4（`185` 行）。
- **差距等级**：P1（按官方示例形态接入前端工具会失败；当前自有 UI 不声明前端工具，所以未触发）。
- **可选改进方向**：
  1. 调整 `ChatService` 空输入判定：识别 `messages` 中含 `role:"tool"`（带 `toolCallId`）或 `resume` 的续跑请求，允许通过并交给 processor；同时保留纯空请求 400 语义（注意与现有 `EMPTY_MESSAGE` 测试兼容）。
  2. 若产品需要前端工具：在 `SessionThread` 注册 `type: 'frontend'` 工具及执行器，确认前端工具结果回传方式（AG-UI 标准推荐 `resume` 或 tool 消息，二者择一并统一后端校验）。
  3. 为前端工具结果续跑、无用户文本请求补后端与前端测试。

#### 2.4.3 工具调用/结果映射与落库

- **结论与影响**：工具调用事件由官方适配器映射；`ChatService` 只是观察 `TOOL_CALL_*` 并落库（`tool_calls`、`message_blocks`），不改变事件内容；`A2UI` 在 `TOOL_CALL_END` 后插入快照但不影响 `TOOL_CALL_RESULT`。前端工具行对未登记工具名有中文兜底。与官方映射对齐；额外优势是工具调用过程可回放。
- **当前实现引用位置**：
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ToolCallRecorder.java:17-85`。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/TurnBlockRecorder.java:19-117`。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiRunEvents.java:45-63`。
  - 测试：`ChatServiceTest.java:360-405`, `407-432`；`SessionHistoryEndpointTest.java:59-115`。
  - 前端展示：`frontend/agent/src/adapters/agui/tool-catalog.ts:22-95`、`frontend/agent/src/features/thread/parts/ToolCallRow.tsx:30-156`。
- **官方文档/标准引用位置**：调研文档 §6（`155-157` 行工具调用/结果映射）。
- **差距等级**：P2（已对齐，额外落库能力）。
- **可选改进方向**：无必须改动；若工具结果较大，可评估截断/摘要策略（当前 `ToolCallRecorder` 原样保存 result 文本）。

### 2.5 状态与记忆

#### 2.5.1 Server-side memory

- **结论与影响**：当前 `hasMemory` 恒为 true，`AguiRequestProcessor` 因此只把本轮新增消息喂给 agent；AgentScope 按 `(userId, sessionId)` 持久化会话状态（`WebAgentApplication.main` 把 `agentscope.state.home` 指向 `<dataDir>/state`），`SessionService.delete` 会调用 `agent.clearContext(userId, sessionId)` 同步清理。与官方示例显式 `server-side-memory: true` 的效果对齐。差异：当前没有 starter 的 `max-thread-sessions` / `session-timeout-minutes` 瞬时会话治理，也没有 TTL 清理；AgentScope 状态长期落盘，可能随会话增长占用磁盘；另外当前展示历史落在 PostgreSQL（`messages`/`tool_calls`/`message_blocks`），AgentScope 模型上下文独立保存，两者一致性靠 `ChatService` 编排保证。
- **当前实现引用位置**：
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:199-218`：`hasMemory` 恒 true，`runtimeContextResolver` 注入 userId；processor 自动补 `sessionId=threadId`（扩展源码 `AguiRequestProcessor.java:141-144`）。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:48-49`, `89-92`：服务端记忆说明与 threadId 绑定会话。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/WebAgentApplication.java:38-40`：`agentscope.state.home` 设置。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/SessionService.java:91-106`：删除会话清理 AgentScope 状态。
  - `../../backend/agent/webagent/src/main/resources/application.yml`：无会话 TTL/上限配置。
- **官方文档/标准引用位置**：调研文档 §3.4（`63-81` 行 `server-side-memory: true`、`max-thread-sessions: 1000`、`session-timeout-minutes: 30`）、§8 注意事项 3（`184` 行，默认 `server-side-memory=false`）。
- **差距等级**：P2（核心语义已对齐，治理能力缺失）。
- **可选改进方向**：如需对齐 starter 治理，增加后台清理任务（按会话最后活跃时间清理 AgentScope state）或接入 starter 的会话管理器；至少提供状态目录容量监控与清理策略。

#### 2.5.2 线程历史与回放接口

- **结论与影响**：官方全栈示例暴露 CopilotKit Runtime 路由（`GET /agui/run/info`、`GET/POST/PATCH/DELETE /agui/run/threads...`、`POST /agui/run/agent/{agentId}/connect` SSE 回放、`POST .../run`、`POST .../stop/{threadId}`）；当前用自建 REST（`GET /api/sessions/{id}/messages` 等）做历史，前端 `use-session-runtime` 把 REST 结果转 assistant-ui 消息并回放。当前前端 `history` adapter 没有 `resume()`，`TurnOnlyHttpAgent` 也未实现 `connect()`，因此页面刷新/切换会话后不能重新接入进行中的 run（依赖 `@assistant-ui/react-ag-ui` 的 `resumeInFlightRun` 需要 `history.resume` 或 `agent.connect`，见依赖源码 `AgUiThreadController.ts:814-842`）；后端也没有 AG-UI `connect` 回放路由。
- **当前实现引用位置**：
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/SessionController.java:29-66`：REST CRUD + `/messages`。
  - `frontend/agent/src/shared/api/endpoints.ts:15-21`：`/api/sessions`、`/api/sessions/{id}/messages`、`/api/agui`。
  - `frontend/agent/src/adapters/runtime/use-session-runtime.ts:49-76`：历史 `load`/`append`，`append` 为空实现，无 `resume()`。
  - `frontend/agent/src/adapters/agui/turn-only-agent.ts:19-23`：仅重写 `requestInit`，无 `connect()`。
- **官方文档/标准引用位置**：调研文档 §5（`130-143` 行，CopilotKit 多路由 Runtime 定义）。
- **差距等级**：P2（当前自有前端功能自洽，但缺少官方式断线重连/回放与 CopilotKit runtime 兼容）。
- **可选改进方向**：若需要“刷新后继续正在生成的回答”，后端可增加按 `threadId` 订阅/重放 SSE 的 connect 端点，或前端接入历史 `resume()` + 持久化中断状态；若只需历史展示，维持 REST 接口并在接入文档说明不是 CopilotKit Runtime。

### 2.6 扩展点

#### 2.6.1 `AguiRuntimeContextResolver`（已对齐，身份安全更强）

- **结论与影响**：当前通过 `AguiRequestProcessor.builder().runtimeContextResolver(...)` 从 `AguiRuntimeContextRequest.getNativeRequest()` 取服务端登录用户 id 注入 `RuntimeContext.userId`，`nativeRequest` 由 `ChatService.aguiRequest` 填入 Sa-Token 当前用户；身份不取 `forwardedProps`，符合调研文档“`forwardedProps` 来自客户端、不能当可信身份来源”的提醒，并额外通过会话归属校验把越权请求挡在 404。差异只是没有使用 starter 的 `AguiRuntimeContextResolver` Bean 自动收集，而是编程式 lambda。
- **当前实现引用位置**：
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:200-218`：`runtimeContextResolver(request -> RuntimeContext.builder().userId((String) request.getNativeRequest()).build())`。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:265-270`：`AguiRuntimeContextRequest` 以 `Transport.CUSTOM` 携带 `nativeRequest=userId`。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:91-92`：会话归属校验。
- **官方文档/标准引用位置**：调研文档 §6（`161-166` 行扩展 Bean 列表）、§8 注意事项 5（`186` 行，身份来源说明）。
- **差距等级**：P2（已对齐）。
- **可选改进方向**：无需改动；如未来接入 starter，可将该 lambda 改为 `AguiRuntimeContextResolver` Bean 并保持从认证上下文取 userId。

#### 2.6.2 `AgentEventConverter` / `AguiEventEnricher`

- **结论与影响**：官方示例注册了自定义 `AgentEventConverter`（把 `CustomEvent` 转成名为 `example_custom_event` 的 `CUSTOM` 并附字段）和 `AguiEventEnricher`（补 `timestamp`/`rawEvent`），starter 会自动按 `@Order` 收集。当前 `AguiAdapterConfig.builder()` 未配置 `eventConverters` 或 `eventEnrichers`，也没有 `BaseEventPropertiesEnricher`（`baseEventPropertiesEnricherEnabled` 默认 false）；因此：
  - 普通 `CustomEvent` 走默认 `CustomAgentEventConverter`，name/value 原样输出（A2A 的 `a2a.progress` 依赖此行为）；
  - 事件无统一 `timestamp`/`rawEvent` 增强（`ChatService` 对缺时间戳的思考/工具帧使用当前时刻兜底，见 `ChatService.java:154-164`, `ToolCallRecorder.java:26`, `TurnBlockRecorder.java:81`）；
  - A2UI 的 `ACTIVITY_SNAPSHOT` 是自写 Flux operator，不是官方 enricher，无法通过配置启用/排序。
- **当前实现引用位置**：
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:183-192`：仅设置 `enableReasoning`。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiRunEvents.java:44-64`：自定义 Flux 变换，不是 `AguiEventEnricher`。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/a2a/A2aDelegateTool.java:52-53`, `102-111`：发出 `CustomEvent("a2a.progress", ...)`。
- **官方文档/标准引用位置**：调研文档 §3.3（`52-61` 行，示例 Converter/Enricher）、§6（`161-166` 行，扩展 Bean 列表）；扩展源码 `AgentEventConverterRegistry.java:69-87`（内置转换器顺序及自定义覆盖规则）、`AguiAdapterConfig.java:44-46`, `204-211`。
- **差距等级**：P2。
- **可选改进方向**：若需要统一事件时间戳/原始事件或自定义事件改写，在 `AgentConfig.aguiAdapterConfig` 中通过 `.eventConverters(List.of(...))` / `.eventEnrichers(List.of(...))` 注册；可把 A2UI 插入逻辑改造成 `AguiEventEnricher` 以便排序与复用，但需注意当前插入依赖 `ChatService` 的记录收口，改造需保留 `records()` 落库。

#### 2.6.3 `AguiAgentAdapterFactory` / 自定义 `AguiRequestBodyParser`

- **结论与影响**：当前使用默认 `AguiAgentAdapterFactory`；Controller 内 `new AguiRequestBodyParser()` 是硬编码实例，若需要替换请求体解析（如自定义 Jackson 配置）必须改 Controller 或继承；starter 场景下官方允许注册 `AguiRequestBodyParser` Bean 与 `AguiAgentAdapterFactory` Bean 自动生效。当前属于扩展点未开放（无对应 Bean/配置入口）。
- **当前实现引用位置**：
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:199-218`：未设置 `adapterFactory`。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatController.java:44-47`, `55`：`bodyParser` 内联 `new`。
- **官方文档/标准引用位置**：调研文档 §6（`161-166` 行扩展 Bean 列表）；扩展源码 `AguiRequestBodyParser.java:22-33`（starter 暴露 Bean、可自定义）与 `AguiRequestProcessor.java:80-83`（adapterFactory 默认值）。
- **差距等级**：P2。
- **可选改进方向**：在 `AgentConfig` 声明 `AguiRequestBodyParser` Bean 并注入 Controller；如需自定义 adapter，声明 `AguiAgentAdapterFactory` Bean 并传入 processor builder。

### 2.7 前端客户端

#### 2.7.1 客户端库与依赖版本

- **结论与影响**：当前前端使用 `@ag-ui/client ^1.0.5`、`@ag-ui/core 1.0.5`、`@assistant-ui/react-ag-ui ^0.1.14`、`@assistant-ui/react ^0.15.40`，通过自定义 `TurnOnlyHttpAgent extends HttpAgent` 直连 `/api/agui`，使用 fetch `ReadableStream` + Cookie；官方独立示例是原生 JS `AguiClient('/agui/run')`，全栈示例是 `@ag-ui/client ^0.0.57` + `@copilotkit/react-core ^1.69.2`。当前协议版本更新（1.0），但没有 CopilotKit 运行时协议与组件生态；调研文档中全栈示例的 CopilotKit 路由不能直接用于当前客户端。
- **当前实现引用位置**：
  - `frontend/agent/package.json:14-23`：`@ag-ui/client ^1.0.5`、`@ag-ui/core 1.0.5`、`@assistant-ui/react-ag-ui ^0.1.14`、`@assistant-ui/react ^0.15.40`。
  - `frontend/agent/src/adapters/runtime/use-session-runtime.ts:1-8`, `28-47`：`TurnOnlyHttpAgent` and `useAgUiRuntime`。
  - `frontend/agent/src/shared/api/http.ts:106-107`：`aguiFetch = apiFetch`。
- **官方文档/标准引用位置**：调研文档 §4.1（`97` 行 `AguiClient('/agui/run')`）、§5（`134-135` 行 CopilotKit 依赖与版本）。
- **差距等级**：P2（实现路线差异，非协议错误；当前前端已适配当前后端）。
- **可选改进方向**：无需为了“看起来像官方示例”更换框架；如未来要接 CopilotKit 或第三方 AG-UI 客户端，按 2.2.1 增加路由/鉴权兼容层即可。

#### 2.7.2 `TurnOnlyHttpAgent`、历史适配与错误处理

- **结论与影响**：`TurnOnlyHttpAgent` 只发送最后一条 assistant/reasoning 之后的消息，与后端 `hasMemory=true` 契约一致，避免历史重复喂入；`useSessionRuntime` 用 REST 历史转 AG-UI 消息回放（兼容老数据拍平与块序列恢复），`append` 为空（服务端持久化）；`useAgUiRuntime` 未配置 `onError`，错误依赖运行时转换为线程状态 / `RUN_ERROR`。行为差异是：当前禁止“重新生成/编辑历史消息”（`LOCAL_CHANGES.md` 第六节），与官方示例（重新发全量历史/前端可编辑）不同，这是服务端记忆下的合理取舍。
- **当前实现引用位置**：
  - `frontend/agent/src/adapters/agui/turn-only-agent.ts:6-23`。
  - `frontend/agent/src/adapters/runtime/use-session-runtime.ts:15-18`, `49-89`：历史加载、画面回放、`append: async () => undefined`、`useAgUiRuntime({ agent, adapters: { history }, suggestions })`、卸载 `agent.abortRun()`。
  - `frontend/agent/src/adapters/agui/replay-messages.ts:1-60`、`blocks-to-messages.ts:1-170`、`history-to-agui.ts:1-72`、`replay-decoration.ts:1-120`。
  - `../../frontend/agent/src/components/assistant-ui/LOCAL_CHANGES.md` 第六节：禁用重新生成/编辑的本地改动说明。
  - `frontend/agent/src/shared/api/http.ts:53-87`：错误信封转 `ApiError`。
- **官方文档/标准引用位置**：调研文档 §4.1（`99-109` 行，客户端发送 `RunAgentInput`）、§4.2（`111-123` 行，最小 SSE 客户端）、§4.3（`125-128` 行，HITL 重新发起 run）。
- **差距等级**：P2（行为差异，配合服务端记忆的设计）。
- **可选改进方向**：若未来开放重新生成/编辑，需先设计服务端上下文回滚/截断协议（当前 AgentScope 状态不支持“截断到某历史消息”）；否则保持禁用并在 UI 文档说明。另外如需要展示 HTTP 4xx/网络错误，可在 `useAgUiRuntime` 传 `onError` 或依赖 `thread` 错误部件统一处理（当前未配置，具体展示路径需联调确认）。

#### 2.7.3 前端额外中间件与停止路径

- **结论与影响**：当前在 `agent.use(...)` 上挂了三组自定义 RxJS 操作符：
  1. `interceptA2uiSnapshots`：拦截 `a2ui-surface` 的 `ACTIVITY_SNAPSHOT`，交给 `@a2ui/react` 渲染器，不再下发 assistant-ui 默认管线；
  2. `translateSubagentEvents`：把后端默认输出的 `CUSTOM subagent.*` 翻译成 assistant-ui 原生 `SUBAGENT_STARTED/FINISHED` 及带 `subagentRunId` 的文本/思考/工具事件，让子 Agent 过程嵌套展示；
  3. `translateA2aProgress`：把 `CUSTOM a2a.progress` 翻译成子作用域事件，挂到 `a2a_delegate` 工具行下。
  这些均超出调研文档的最小示例能力，属于当前实现额外能力且与后端 2.0.5 默认事件形态匹配。停止方面，前端停止按钮/Escape 走 `composer.cancel()` / `agent.abortRun()` 断开 SSE，触发后端 `doOnCancel → agent.interrupt`；后端相反提供 `/api/sessions/{id}/stop` 但当前前端未使用（检索前端源码未发现调用）。优雅停机由 `ContextClosedEvent` 主动中断活动会话。这些行为在官方 starter 中未完整给出，但符合“断连即中断”约定。
- **当前实现引用位置**：
  - `frontend/agent/src/adapters/runtime/use-session-runtime.ts:37-45`, `76-87`。
  - `frontend/agent/src/adapters/a2ui/a2ui-mapping.ts:216-234`。
  - `frontend/agent/src/adapters/agui/subagent-events.ts:18-21`, `70-225`。
  - `frontend/agent/src/adapters/agui/a2a-progress.ts:14-15`, `62-162`。
  - `frontend/agent/src/features/thread/SessionThread.tsx:90-104`；`frontend/agent/src/adapters/runtime/use-session-runtime.ts:81-87`。
  - `backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java:186-189`, `241-249`；`backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatController.java:59-63`。
- **官方文档/标准引用位置**：调研文档 §4.2（`116-123` 行事件分发覆盖）、§6（`145-166` 行事件映射/扩展点）。
- **差距等级**：P2（额外能力，已对齐当前后端扩展事件）。
- **可选改进方向**：
  - 确认 `subagent.*` / `a2a.progress` 事件契约定型；若未来升级 AgentScope 扩展，需同步复核 `SubagentEventConverter` 的 payload 字段（当前前端按 `source/type/delta/toolName/toolCallId/state/toolCallCount` 解析）。
  - `/api/sessions/{id}/stop` 若保留，建议补前端调用或接入测试；当前靠断连中断已满足 UI 停止，但直接调用该端点时的状态归类需按 2.4.1 的 `deriveStatus` 复核。

### 2.8 官方文档/标准自身局限与需人工确认项

1. **`emit-state-events` 与状态转换**：调研文档 §3.4 把 `emit-state-events: true` 列为官方示例关键配置，但 `agentscope-extensions-agui:2.0.5` 源码中该开关无使用点、`AguiStateConverter` 无调用点；无法确认 starter 2.0.5 是否在 starter 层另行处理（本地 Maven 缓存只有 starter `2.0.3`/`2.0.4`/`2.1.0-BETA1`，未见 `2.0.5`）。当前实现不产生 STATE 事件，需人工确认是否是版本缺陷/文档超前，再决定是否自实现。
2. **`run-timeout` 配置**：调研文档 §3.4 示例设置 `run-timeout: 10m`；当前 `AguiAdapterConfig.getRunTimeout()` 在 extension 2.0.5 源码中无调用点。由于当前不使用 starter，仅靠默认 `Duration.ofMinutes(10)` 不会自动生效；是否由 AgentScope/Spring 其他层限制需人工确认（当前 `spring.mvc.async.request-timeout: 0` 明确不设 MVC 超时，见 `application.yml:27-29`）。
3. **`resume[]` 的中断类型限制**：扩展 `AguiResumeCoordinator.shouldPassResumeInterrupt` 仅把 `reason == "tool_call"` 且 `toolCallId` 非空的中断写入 `RuntimeContext` 供 resume 转换；`input_required` 等 reason 不会走该路径（`AguiInterruptConstants` 定义了 `input_required`，但 2.0.5 扩展源码未发现生成 `input_required` 中断的转换器）。需确认这是标准/扩展 2.0.5 的预期支持范围。
4. **官方示例 HITL 与 `resume[]` 的差异**：调研文档 §8 注意事项 4 已说明，`agentscope-examples/agui/index.html` 的审批演示是“前端工具结果作为 `role:"tool"` 消息回传并重跑”，并非官方文档推荐的服务端 `resume[]` 协议；当前实现两者都未闭环（tool 消息续跑被 400 拒、resume 无前端入口），因此“对齐官方示例”与“对齐 AG-UI 标准 resume”需分别验收。
5. **CopilotKit 示例路由不是 AG-UI 协议标准**：调研文档 §5 的 `/agui/run/info`、`/agui/run/threads...`、`/agui/run/agent/{agentId}/connect` 等是 CopilotKit Runtime v2 的路由约定，不是 AG-UI 协议本身的端点规范；当前使用 assistant-ui 直连方案，不实现这些路由属于路线差异而非协议违规。
6. **AG-UI 标准错误终态与 HTTP 语义**：AG-UI 标准关注流内 `RUN_ERROR`/`RUN_FINISHED` 互斥；官方 starter 也选择把错误放进流内。当前在起流前返回 4xx JSON 是对 HTTP 语义和自有前端错误处理的增强，但对外部只解析 SSE 的客户端属于不可见差异，建议在接入文档中明确。

## 3. 按优先级排序的改进清单

### P0（未发现）

本次核查未发现导致 AG-UI 基本流式对话不可用的 P0 阻断问题：`RunAgentInput` 解析、SSE 帧、文本/思考/工具事件、错误终态互斥、鉴权与会话归属均有实现与测试覆盖（见 `AguiChatEndpointTest`、`ChatServiceTest`、`ChatServiceStatusTest`）。

### P1

1. **补齐 HITL interrupt / `resume[]` 端到端闭环**（对应 2.4.1）
   - 后端补 `resume[]` 集成测试，覆盖 `RequireUserConfirmEvent`/挂起工具、`resolved/cancelled`、缺失/未知/重复 interruptId、`AGUI_INTERRUPT_CONTRACT_ERROR`。
   - 前端接入 `useAgUiInterrupts` / `useAgUiSubmitInterruptResponses`（或库的 tool approval seam），让自定义 `ToolCallRow` 渲染审批/拒绝/取消操作，而不是只显示“等待工具结果”。
   - 修正 `ChatService.deriveStatus`/`isWaitingForUser`：将“等待用户确认/挂起”与“用户停止”区分，避免确认类中断落库为 `stopped`；必要时把 interrupt 状态持久化以支持刷新恢复。
2. **兼容前端工具结果续跑**（对应 2.4.2）
   - 调整 `ChatService` 空输入校验：允许仅含 `role:"tool"`（带 `toolCallId`）或 `resume` 的续跑请求，保留真正空请求的 400；确认 `TurnOnlyHttpAgent` 在该场景的消息切片正确。
   - 若产品需要前端工具，补充前端 `type: 'frontend'` 工具声明、执行与结果回传完整链路及测试。

### P2

3. **多 Agent 路由与官方路径兼容**（对应 2.2.1、2.2.4）：按需增加 `/agui/run[/{agentId}]` 兼容路径、`X-Agent-Id`、Agent 注册表/`AguiAgentRegistry`；若不支持，明确拒绝/文档声明。
4. **补齐 Token Usage 与 STATE 能力**（对应 2.3.2、2.3.3）：明确是否支持；支持则开启 `emitTokenUsage(true)`、前端解析 `CUSTOM token_usage`，并基于状态来源实现或标注 `STATE_SNAPSHOT/STATE_DELTA` 不适用。
5. **配置化 AG-UI 参数与超时/会话治理**（对应 2.1.3、2.5.1）：将 `emitTokenUsage`、`emitToolCallArgs`、`runTimeout`（若确认可生效）、会话 TTL/上限等配置化。
6. **启用官方扩展点**（对应 2.6.2、2.6.3）：注册 `AguiRequestBodyParser` Bean；按需注册 `AgentEventConverter`、`AguiEventEnricher`（timestamp/rawEvent）、`AguiAgentAdapterFactory`；可将 A2UI 插入封装重构为 enricher（保留落库记录契约）。
7. **断线重连/回放与 CopilotKit 兼容（如需要）**（对应 2.5.2、2.7.1）：增加 connect/订阅式 SSE 或 `history.resume()`，以及线程/运行中状态恢复；仅在需要 CopilotKit 生态时补齐 Runtime 路由。
8. **测试与文档补强**（对应 2.4.1、2.7.2、2.8）：补 `resume`、agentId 路由、token_usage、STATE、前端工具结果、审批 UI 的测试；在接入文档中记录 `/api/agui` 与官方 `/agui/run` 的差异、HTTP 4xx 语义、单 Agent 限制以及 2.0.5 下 `emit-state-events`/`run-timeout` 的源码核查结果。

## 4. 附：核查范围与未覆盖项

### 4.1 已核查文件（仓库相对路径）

- 后端主链：
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatController.java`
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ChatService.java`
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/chat/SessionController.java`
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/chat/SessionService.java`
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/chat/ToolCallRecorder.java`
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/chat/TurnBlockRecorder.java`
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java`
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/config/MeetingRoomAssistant.java`
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/config/CorsConfig.java`
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/config/SaTokenConfig.java`
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/config/OpenApiConfig.java`
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiRunEvents.java`
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/A2uiActionInput.java`
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/AskUserTool.java`
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/a2ui/RenderA2uiTool.java`
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/a2a/A2aDelegateTool.java`
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/exception/GlobalExceptionHandler.java`
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/exception/ErrorCode.java`
  - `../../backend/agent/webagent/src/main/java/com/dzc/webagent/WebAgentApplication.java`
  - `../../backend/agent/webagent/src/main/resources/application.yml`
  - `../../backend/agent/webagent/src/main/resources/schema.sql`
  - `../../backend/agent/webagent/pom.xml`、`backend/agent/pom.xml`
- 后端测试：
  - `../../backend/agent/webagent/src/test/java/com/dzc/webagent/AguiChatEndpointTest.java`
  - `../../backend/agent/webagent/src/test/java/com/dzc/webagent/ChatServiceTest.java`
  - `../../backend/agent/webagent/src/test/java/com/dzc/webagent/ChatServiceA2uiTest.java`
  - `../../backend/agent/webagent/src/test/java/com/dzc/webagent/chat/ChatServiceStatusTest.java`
  - `../../backend/agent/webagent/src/test/java/com/dzc/webagent/config/AgentConfigTest.java`
  - `../../backend/agent/webagent/src/test/java/com/dzc/webagent/RequestValidationTest.java`
  - `../../backend/agent/webagent/src/test/java/com/dzc/webagent/SessionHistoryEndpointTest.java`
  - `../../backend/agent/webagent/src/test/java/com/dzc/webagent/CorsTest.java`
  - `../../backend/agent/webagent/src/test/java/com/dzc/webagent/OpenApiSchemaTest.java`
- 前端：
  - `../../frontend/agent/package.json`
  - `../../frontend/agent/src/shared/api/endpoints.ts`、`http.ts`
  - `../../frontend/agent/src/adapters/runtime/use-session-runtime.ts`
  - `../../frontend/agent/src/adapters/agui/index.ts`、`turn-only-agent.ts`、`subagent-events.ts`、`a2a-progress.ts`、`tool-catalog.ts`、`replay-messages.ts`、`blocks-to-messages.ts`、`history-to-agui.ts`、`replay-decoration.ts`
  - `../../frontend/agent/src/adapters/a2ui/a2ui-mapping.ts`、`session-a2ui.ts`、`action-send.ts`
  - `../../frontend/agent/src/features/thread/SessionThread.tsx`、`parts/thread-components.ts`、`parts/ToolCallRow.tsx`、`parts/ProcessBlock.tsx`
  - `../../frontend/agent/src/entities/message/types.ts`、`api.ts`；`frontend/agent/src/entities/session/api.ts`、`use-start-session.ts`
  - `../../frontend/agent/src/components/assistant-ui/elements/tool-fallback.aui.tsx`、`LOCAL_CHANGES.md`
  - `../../frontend/agent/src/features/home/HomePage.tsx`、`app/router.tsx`
- 依赖源码（本地缓存）：
  - `~/.m2/repository/io/agentscope/agentscope-extensions-agui/2.0.5/agentscope-extensions-agui-2.0.5-sources.jar`（`AguiRequestProcessor`、`AguiResumeCoordinator`、`AguiAgentAdapter`、`AguiAdapterConfig`、`AguiStreamContext`、所有 converter、`RunAgentInput`/`AguiResume`/`AguiMessage`/`AguiEvent` 等）
  - `~/.m2/repository/io/agentscope/agentscope-core/2.0.5/agentscope-core-2.0.5-sources.jar`（`PermissionEngine`、`PermissionContextState`、`ReActAgent` 权限路径）
  - `~/.m2/repository/io/agentscope/agentscope-harness/2.0.5/agentscope-harness-2.0.5-sources.jar`（`HarnessAgent` 默认工具/权限/状态）
  - `../../frontend/agent/node_modules/@assistant-ui/react-ag-ui`（`useAgUiRuntime`、`AgUiThreadController`、`subscriber`、`run-activity`、`tool-approval`、`conversion-tools`）
  - `../../frontend/agent/node_modules/@ag-ui/client`（`HttpAgent` 请求字段/协议版本）

### 4.2 未覆盖项与需人工确认

1. **未运行构建与测试**：本次只做静态源码核查与测试用例阅读，未执行 `mvn test`、`npm test`；测试是否在当前环境通过需另行验证（集成测试需要 PostgreSQL 与 `WEBAGENT_TEST_DATABASE_PASSWORD`）。
2. **未做端到端联调**：未启动 WebAgent/前端，未用真实模型、真实权限模式或真实 Nacos/A2A 服务验证事件流与 HITL；`RequireUserConfirmEvent` 在当前配置下是否会被真实触发（当前 `PermissionContextState` 为默认 trivial，仅走 `ToolBase.checkPermissions`；当前仓库自定义工具均显式 allow/readOnly，内置工具多数未覆盖 `checkPermissions`，但 `PlanModeTools` 等上游工具有覆盖，是否启用需确认）。
3. **starter 2.0.5 未在本地缓存**：本地 `~/.m2` 只有 `agentscope-agui-spring-boot-starter` 的 `2.0.3`、`2.0.4`、`2.1.0-BETA1`，没有 `2.0.5` 源码/jar；因此关于 `emit-state-events`、`run-timeout`、starter 会话管理（`max-thread-sessions`/`session-timeout-minutes`）在 2.0.5 的最终行为，只能确认 `agentscope-extensions-agui:2.0.5` 层未发现调用点，需人工核对 starter 或升级版本。
4. **调研文档所引 GitHub 行号未逐一在线抓取**：本报告以调研文档 `agentscope-java-v2.0.5-AGUI-官方示例.md` 的转述及本地 2.0.5 依赖源码为依据，未重新访问 GitHub 拉取 `docs/v2/zh/integration/protocol/agui.md#L270-L346` 等原文；若需逐字对齐官方文档，需补充在线核对。
5. **当前实现中前端错误展示路径**：`useAgUiRuntime` 未传 `onError`；4xx/`RUN_ERROR` 在 UI 上的具体呈现依赖 assistant-ui 内部错误状态，未做浏览器级验证（需人工确认或联调）。
6. **非 AG-UI 业务代码未逐行审计**：会议室服务、A2A/Nacos 发现、A2UI 渲染器内部、管理后台、认证实现等只在与 AG-UI 事件/工具/会话相关处阅读，未做全面安全/性能审计。
