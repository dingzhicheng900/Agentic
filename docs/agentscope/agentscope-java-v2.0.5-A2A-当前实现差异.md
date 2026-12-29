# AgentScope Java v2.0.5 A2A 官方接入 vs 当前实现差异报告

> **状态（2026-12-29）：改进清单已逐项决策，结论如下。正文为决策前快照，行号与结论可能已漂移。**
> 决策前置核实：AgentScope Java v2.0.5 官方 A2A 扩展锚定 A2A 0.3（`agentscope-dependencies-bom` 中 `io.github.a2asdk:*:0.3.3.Final`），
> 本仓库 a2a-sdk 锁定 A2A 1.0（`org.a2aproject.sdk` 1.5.1.Final）。因此"迁官方 server/client/Nacos 扩展"在 1.0 路线下不可行，
> S5/N1/C1/C3 的共同前置是官方升级到 1.0 SDK。
> S1 根路径 well-known：不做——内部消费方（webagent 走 Nacos 端点、mastercontrol 剥 `/a2a` 后缀）都不走标准根路径发现；
> 外部标准客户端接入时再补（可参考 a2a-agents 1.0 基座）。
> S2 任务生命周期方法：本期不做，后续安排——单轮执行模型任务不持久化，`GetTask`/`SubscribeToTask` 查无可查；与 S3 同批推进。
> S3 取消/中断传播：后续安排——与 S2 同批；接长任务或贵模型委派前必须做。
> S4 鉴权：不做——当前全回环部署无暴露面；红线：非回环部署前必须补（fail-closed + 卡片 `securitySchemes/security` + 调用方凭据）。
> S5 服务端装配：不做——沿 2026-12-28 最小抽取版决策，且官方扩展仅支持 0.3（见上）。
> S6/S7/S8/S9：不做——缺失卡片字段无读者；盲加 SSE 事件名有弄坏现有互操作的反向风险；任务存储注入点无需求方；`enabled` 等属性无使用场景。
> C1/C3 客户端：后续安排——远端 Agent 改以 `A2aAgent` 子 Agent 形态挂载（类推 meetingroom 的 `agent_spawn` 挂法），
> 受官方扩展仅支持 0.3 制约，待官方升 1.0 后评估；静态卡片/well-known 发现届时一并考虑。
> C2/C5：不做——与 expressagent 单轮定位自洽（服务端不保留开放任务）；参数收敛/截断/中文文案是有意的安全与体验设计。
> C4 channel 约定：文档化——已写入 a2a-sdk README"处理器约定"。
> N1 Nacos 配置语义：不做——同 S5；待官方升 1.0 后再评估"直接切官方 vs 继续自研"。
> N2/N3：不做——当前 `AgentCard` 与 `A2aAgent` 1:1，孤儿卡风险未兑现；发现白名单/版本筛是有意安全收敛，跨主机 HTTP 过滤待跨主机部署时再放开。
> N4 降级矩阵：文档化——已写入 a2a-sdk README"Nacos 注册与发现"。
> X1 mastercontrol 剥 `/a2a` 推导：不做——当前三端点均以 `/a2a` 结尾恰好工作；接第四个形态不同的服务前改为直用 Nacos 接口 URL。
> X2/X3/X4：不做——三协议对照是 a2a-agents 的存在价值；meetingroom/webagent 暴露 A2A 无调用方，webagent 还需处理鉴权隔离。
> T1 Nacos 目录单测：待确认（建议维持现状，单测留后续批次）。
> O1：无动作——调研文档 §6 已记录 5 处漂移。
> O2 过期链接与注释：待确认（建议本期修正 expressagent README 两处失效链接与 `A2aAgentRegistryTest` 类注释）。

> 对比基线：调研文档 [agentscope-java-v2.0.5-A2A-官方示例.md](agentscope-java-v2.0.5-A2A-官方示例.md)（AgentScope Java `v2.0.5`，commit `5df96ea`）。
> 当前实现范围：`../../backend/agent/a2a-sdk`、`backend/agent/expressagent`、`backend/agent/webagent`、`backend/agent/meetingroom`、`backend/mastercontrol`、`backend/a2a-agents`。
> 本文只做静态复核，未修改任何业务代码、配置或文档，未执行构建/测试；忽略所有 `target/` 目录。

## 0. 等级定义

| 等级 | 含义 |
| --- | --- |
| P0 | 协议标准/核心互操作被阻断，或存在不可接受的安全/正确性风险，应优先处理 |
| P1 | 关键能力缺失、行为与官方明显不一致或存在生产化风险，有可行替代路径 |
| P2 | 增强、兼容性、文档与测试完善项，或当前有意收敛的差异 |

## 1. 摘要结论表

| 编号 | 分类 | 主题 | 结论 | 等级 |
| --- | --- | --- | --- | --- |
| A1-A6 | 已对齐 | 协议 1.0 / JSON-RPC / AgentCard / SSE / Nacos 基本面 | 当前实现基于官方 A2A Java SDK 1.5.1.Final 自建 `a2a-sdk`，阻塞/流式、卡片校验、Nacos 注册发现的基本闭环可用 | — |
| S1 | 缺失/行为差异 | well-known 端点路径 | 仅提供 `/agents/{agentId}/.well-known/agent-card.json`，没有标准根路径 `/.well-known/agent-card.json`；单 Agent 也被放到 `/agents/{id}` 下 | **P0** |
| S2 | 缺失/行为差异 | JSON-RPC 方法集与任务生命周期 | 仅支持 `SendMessage`、`SendStreamingMessage`；`GetTask`、`CancelTask`、`SubscribeToTask`、`ListTasks`、推送配置均返回 `-32601`；`A2aExecutor.cancel` 不可达 | **P1** |
| S3 | 行为差异 | 取消/中断传播 | 服务端断连只取消 SDK 事件订阅，不中断业务 `AgentStreamHandler`；客户端超时只结束本地等待，不关闭远端 SSE、不发送 `CancelTask` | **P1** |
| S4 | 缺失 | 鉴权与安全 | 服务端固定匿名用户、`a2a.authorization-required` 默认 `false`（fail-open），未装配 `TaskAuthorizationProvider`；卡片无 `securitySchemes/security` | **P1** |
| S5 | 架构差异 | 服务端装配方式 | 未使用 `AgentScopeA2aServer` / `agentscope-a2a-spring-boot-starter`；使用 `@EnableA2aServer` + 自定义 Spring MVC Controller，无自动配置、`postEndpointReady`、`AgentRunner` | **P1** |
| C1 | 架构/行为差异 | 客户端接入方式 | WebAgent 未使用 AgentScope `A2aAgent`/`AgentCardResolver`/`WellKnownAgentCardResolver`/`NacosAgentCardResolver`，而是自研 `ToolBase` + 官方 A2A Java SDK `JSONRPCTransport` | **P1** |
| N1 | 架构/配置差异 | Nacos 接入 | 未使用 AgentScope `NacosAgentRegistry`/`NacosAgentCardResolver` 与 Nacos Starter；自研 `a2a-sdk-nacos`，配置前缀与默认启用语义不同 | **P1** |
| S6 | 行为差异 | AgentCard 字段与配置方式 | 卡片在 Java 代码中定义，缺少 `provider`、`documentationUrl`、`iconUrl`、`securitySchemes`、`security`、`additionalInterfaces` 等配置项；无 `agentscope.a2a.server.card.*` 属性绑定 | P2 |
| S7 | 行为差异 | SSE 帧格式 | 使用官方 `SseFormatter` 输出 `data + id`，没有官方 Starter 的 `event: jsonrpc` 事件名 | P2 |
| S8 | 缺失 | 服务端可替换扩展点 | 硬编码 `InMemoryTaskStore`/`QueueManager`/`PushNotificationSender.NOOP`，未暴露 TaskStore、QueueManager、PushNotificationConfigStore、AgentRegistry 注入点 | P2 |
| S9 | 行为差异 | 配置属性覆盖 | 仅绑定 `a2a.authorization-required` 与两个超时；缺 `enabled`、`complete-with-message`、`require-inner-message`、`transports.jsonrpc.enabled` 等 | P2 |
| C2 | 行为差异 | 客户端任务状态语义 | 非 `COMPLETED` 一律返回中文错误，不返回 `_agentscope_a2a_task_id`/`_agentscope_a2a_task_state` 元数据，不保留 `INPUT_REQUIRED`/`AUTH_REQUIRED` 开放任务 | P2 |
| C3 | 行为差异 | 客户端发现方式 | 仅支持 Nacos 目录，缺少直接 AgentCard、well-known 静态发现；官方三种方式（直接卡片/well-known/Nacos）未齐备 | P2 |
| N2 | 行为差异 | Nacos 注册语义 | 注册源是全部 `AgentCard` Bean，而非 `A2aAgent` 绑定集合；单卡注册失败不阻断启动；注册由 `ApplicationRunner` 触发而非 `postEndpointReady()` | P2 |
| N3 | 额外能力/主动收敛 | Nacos 发现目录 | 自研 TTL 5 分钟懒刷新、分页、1.0.x + JSONRPC 过筛、出站 URL 白名单、旧快照降级；映射时丢弃 `provider`/`security` 等字段 | P2 |
| X1 | 行为差异/额外能力 | mastercontrol | 直接使用官方 A2A Java SDK 并支持 0.2.5/0.3/1.0 三版本；要求 Nacos 启动可用；通过去掉 `/a2a` 后缀推导 well-known base URL | P2 |
| X2 | 额外能力 | a2a-agents 参考工程 | 内置 0.2.5/0.3/1.0 三协议基座，1.0 基座使用根路径 `/.well-known/agent-card.json` 与 `/a2a`，与 `a2a-sdk-server` 的 `/agents/{id}` 路由不同 | P2 |
| X3 | 缺失/范围确认 | meetingroom 暴露 A2A | `../../backend/agent/meetingroom` 未暴露任何 A2A；其 A2A 服务端形态只存在于独立的 `backend/a2a-agents/meeting-room-agent` | P2 |
| T1 | 测试覆盖 | 测试 | 协议主路径与错误码覆盖较好；缺少服务端取消/鉴权/断连传播、Nacos 目录单测、AgentScope 客户端互操作与真实 Nacos CI | P2 |
| O1 | 文档自身不一致 | 官方调研文档 §6 | 官方 v2 文档代码片段与 v2.0.5 源码存在 5 处 API 漂移 | P2 |
| O2 | 文档自身不一致 | 当前仓库文档 | 存在过期链接与与实现不符的注释/说明（如 expressagent README 链接的 `webagent/docs/specs` 不存在） | P2 |

## 2. 已对齐项（A1-A6）

| 编号 | 已对齐内容 | 当前实现位置 | 官方依据 |
| --- | --- | --- | --- |
| A1 | A2A 1.0 + JSON-RPC 2.0：`jsonrpc=2.0`、`id` 回显、`A2A-Version: 1.0` 校验、标准错误码 `-32700/-32600/-32601/-32602`；阻塞/流式均通过官方 A2A Java SDK 1.5.1.Final 客户端回环验证 | `backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/a2a/A2aJsonRpcSupport.java:37-114`；`backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/a2a/A2aController.java:67-107`；`backend/agent/expressagent/src/test/java/com/dzc/expressagent/A2aEndpointTest.java:132-213,309-417` | 调研文档 §4.2 L125-159、§3.5 L109-117；`docs/v2/zh/integration/protocol/a2a.md` |
| A2 | AgentCard 1.0 核心字段（`name/description/version/capabilities/defaultInputModes/defaultOutputModes/skills/supportedInterfaces/preferredTransport`）通过官方 SDK `AgentCardValidator`、golden 快照，并与 Nacos 模型核心字段语义一致 | `backend/agent/expressagent/src/main/java/com/dzc/expressagent/config/ExpressAgentConfig.java:51-73`；`backend/agent/expressagent/src/test/java/com/dzc/expressagent/AgentCardContractTest.java:36-75`；`backend/agent/expressagent/src/test/resources/contracts/express-agent-card.json:1-40` | 调研文档 §3.2 L51-70、§4.4 L178-179 |
| A3 | JSONRPC 传输通过 `META-INF/services/org.a2aproject.sdk.server.TransportMetadata` 声明，满足官方 SDK `AgentCardValidator` 的 ServiceLoader 发现要求 | `backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/a2a/JsonRpcTransportMetadata.java:7-17`；`../../backend/agent/a2a-sdk/a2a-sdk-server/src/main/resources/META-INF/services/org.a2aproject.sdk.server.TransportMetadata` | 当前仓库已记录的官方 SDK 接入坑：`backend/agent/expressagent/README.md:80-82` |
| A4 | 流式使用 `Flow.Publisher` + `ResponseBodyEmitter` + 官方 `SseFormatter`，artifact 首块 `append=false`、后续 `append=true`、`lastChunk` 透传；客户端按 `artifactId` 聚合 | `backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/a2a/A2aController.java:117-186`；`backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/a2a/A2aExecutor.java:83-115`；`backend/agent/expressagent/src/test/java/com/dzc/expressagent/A2aEndpointTest.java:215-275` | 调研文档 §3.5 L113；官方 A2A SDK `SseFormatter`（本地 `a2a-java-sdk-server-common` 1.5.1.Final 源码核实） |
| A5 | Nacos 3 AI Registry 注册 `SERVICE` 卡片与端点、停机注销、发现端按 Nacos 3 `AiService.agent()` 读取卡片 | `backend/agent/a2a-sdk/a2a-sdk-nacos/src/main/java/com/dzc/a2a/nacos/registry/NacosAgentRegistrar.java:51-92`；`backend/agent/a2a-sdk/a2a-sdk-nacos/src/main/java/com/dzc/a2a/nacos/discovery/NacosAgentCatalog.java:101-150` | 调研文档 §5.1 L201-206、§5.2 L207-230 |
| A6 | 超时配置项语义（Agent 完成等待、流式消费等待）与官方属性名一致，只是前缀为 `a2a` 而非 `agentscope.a2a.server` | `backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/config/A2aServerProperties.java:9-27` | 调研文档 §4.4 L178 |

## 3. 逐项差异

### 3.1 服务端协议与端点

#### S1 [P0] 标准 well-known 端点缺失，路径带 `/agents/{agentId}` 前缀

- **结论与影响**：当前所有 Agent 的卡片端点都是 `GET /agents/{agentId}/.well-known/agent-card.json`，没有根路径 `GET /.well-known/agent-card.json`。单 Agent 也被强制放在 `/agents/{id}` 下。按调研文档示例使用 `WellKnownAgentCardResolver.builder().baseUrl("http://host:port")`（默认 `relativeCardPath=/.well-known/agent-card.json`）时，会请求根路径并得到 404；只有把 baseUrl 精确设为 `http://host:port/agents/{agentId}` 才能发现。标准 A2A well-known 发现链路因此不可直接使用。
- **当前实现**：`backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/a2a/A2aController.java:57-61`；路由前缀与多卡片说明见 `backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/a2a/A2aAgentRegistry.java:22-56`；端点表见 `backend/agent/a2a-sdk/README.md:49-57`；示例固定 `/agents/echo-agent`：`backend/agent/a2a-sdk/EXAMPLE.md:74,199`。当前仓库已有根路径对照实现：`backend/a2a-agents/a2a-protocol-100/src/main/java/com/dzc/a2aagents/protocol100/A2a100Controller.java:55-60`。
- **官方文档/代码**：调研文档 §3.3 L72-93（`WellKnownAgentCardResolver` 默认相对路径 `/.well-known/agent-card.json`）；§4.3 L170（官方 Starter `AgentCardController` 为 `GET /.well-known/agent-card.json`）；§7 L243。
- **可选改进方向**：为单 Agent 应用补充根路径 `/.well-known/agent-card.json`（可作为可配置路径），多 Agent 保留 `/agents/{agentId}/...` 供显式访问；或在 SDK 中统一提供“单卡片根路径 + 多卡片前缀”两种模式，并保证 `AgentCard.supportedInterfaces` 中公布的地址与 Nacos 登记端点同源。

#### S2 [P1] JSON-RPC 方法集仅支持 SendMessage / SendStreamingMessage，任务生命周期方法缺失

- **结论与影响**：当前 Controller 在信封校验阶段只放行 `SendMessage` 与 `SendStreamingMessage`，其他方法一律 `MethodNotFoundError(-32601)`。官方 A2A Java SDK 的 `JSONRPCHandler` 实际提供 `GetTask`、`CancelTask`、`SubscribeToTask`、`ListTasks`、`Get/Create/Delete/ListTaskPushNotificationConfig`、`GetExtendedAgentCard` 等完整方法；当前服务端把任务查询、取消、重连订阅、推送配置、扩展卡片全部裁掉，`A2aExecutor.cancel` 永远不会被调用。AgentScope 客户端在取消/超时时会尽力发送 `CancelTask`，当前服务端会返回 `-32601`。
- **当前实现**：方法白名单 `backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/a2a/A2aJsonRpcSupport.java:73-91`；`A2aExecutor.cancel()` 已实现但不可达：`backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/a2a/A2aExecutor.java:46-50`；README 明确“只支持两种方法”：`backend/agent/a2a-sdk/README.md:57`；expressagent 明确不做 `GetTask`/`CancelTask`：`backend/agent/expressagent/README.md:101-103`；测试断言 `GetTask` 返回 `-32601`：`backend/agent/expressagent/src/test/java/com/dzc/expressagent/A2aEndpointTest.java:334-341`。
- **官方文档/代码**：调研文档 §3.5 L116（客户端取消/超时尽力取消远端任务）；§4.2 L154-159（官方服务器组件包含任务存储/队列/推送配置）；调研文档引用的 `agentscope-extensions-a2a-server`（GitHub 链接见 §1 L27）。另经本机 `~/.m2` 中官方 A2A Java SDK 1.5.1.Final `JSONRPCHandler.java` 源码核实，上述方法均有实现。
- **可选改进方向**：在 `A2aJsonRpcSupport.envelopeMethod` 放行 SDK 已支持的查询/取消/订阅方法，或将 `JSONRPCHandler` 的方法分发下沉到 SDK；把 `CancelTask` 接到 `A2aExecutor.cancel` 并实际中断执行；对不支持的方法保持 `-32601` 并文档化能力矩阵。

#### S3 [P1] 取消/超时不会传播到业务处理线程

- **结论与影响**：服务端流式断连时，`ResponseBodyEmitter` 的 `onTimeout/onError/onCompletion` 只取消响应式订阅并调用 `ServerCallContext.invokeEventConsumerCancelCallback()`，没有通知 `AgentStreamHandler.stream()` 或中断其虚拟线程；`A2aExecutor.cancel()` 只调用 `emitter.cancel()`，也没有向业务层传递取消信号。客户端 `A2aDelegateTool` 的超时只结束本地等待（代码注释明确“不代表远端任务已取消”），既未关闭上游 `sendMessageStreaming` 连接，也未发送 `CancelTask`。结果是模型/工具循环可能在客户端放弃后继续执行，产生资源与费用浪费。
- **当前实现**：`backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/a2a/A2aController.java:125-136,163-185`；`backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/a2a/A2aExecutor.java:46-50,83-115`；`backend/agent/webagent/src/main/java/com/dzc/webagent/a2a/A2aDelegateTool.java:58-60,112-118,150-161`。
- **官方文档/代码**：调研文档 §3.5 L116（客户端取消或超时会关闭默认 JSON-RPC SSE 流，并在已知任务 id 时后台线程尽力取消远端任务，预算 2 秒）；§4.2 L144（`postEndpointReady` 生命周期）。服务端内部取消传播细节调研文档未展开，**需人工确认** AgentScope 服务端实现。
- **可选改进方向**：在 `AgentStreamHandler` 契约中增加取消令牌/可中断上下文；客户端超时/断开时关闭 SSE 订阅并将已知 `taskId` 通过 `CancelTask` 上报（或改用 AgentScope `A2aAgent` 的内置取消语义）；服务端把 `CancelTask` 与断连回调统一映射为业务线程中断。

#### S4 [P1] A2A 端点无鉴权、默认 fail-open，卡片无安全声明

- **结论与影响**：`A2aJsonRpcSupport.callContext` 固定使用 `UnauthenticatedUser.INSTANCE`；`A2aServerProperties.authorizationRequired` 默认 `false`；`A2aConfigProvider` 用该值覆盖官方 SDK 默认的 fail-closed 行为；未装配 `TaskAuthorizationProvider`。README 也说明“仅开启授权开关无法完成身份认证”。ExpressAgent 虽然通过 `server.address: 127.0.0.1` 局限本机，但一旦对外暴露即无认证；卡片也未声明 `securitySchemes/security`，无法向调用方表达鉴权要求。官方 Card 配置属性明确包含 `security-schemes` 与 `security`，`WellKnownAgentCardResolver` 也支持 `authHeaders`。
- **当前实现**：`backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/a2a/A2aJsonRpcSupport.java:137-141`；`backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/config/A2aServerProperties.java:9-17`；`backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/config/A2aConfigProvider.java:17-24,40-49`；`backend/agent/a2a-sdk/README.md:76`；`backend/agent/expressagent/src/main/resources/application.yml:1-5`；卡片未设置安全字段：`backend/agent/expressagent/src/main/java/com/dzc/expressagent/config/ExpressAgentConfig.java:51-73`。
- **官方文档/代码**：调研文档 §4.4 L178-179（`card.security-schemes`、`card.security`）；§3.3 L81-85（`authHeaders`）；§4.2 L154-159（`AgentRegistry` 等扩展）；§3.2 L25-43。官方 A2A SDK `META-INF/a2a-defaults.properties` 默认 fail-closed 见当前 README `backend/agent/expressagent/README.md:82`。
- **可选改进方向**：提供可插拔鉴权（API Key / Bearer / 对接现有 Sa-Token 或网关），实现 `TaskAuthorizationProvider`；非回环部署默认 fail-closed；在 AgentCard 中输出 `securitySchemes/security` 并在文档给出调用方 `authHeaders` 配置方式。

#### S5 [P1] 服务端未使用 AgentScope `AgentScopeA2aServer` / Spring Boot Starter

- **结论与影响**：当前服务端是自研 `com.dzc.a2a.server`，依赖官方 A2A Java SDK（`org.a2aproject.sdk:a2a-java-sdk-server-common`、`a2a-java-sdk-transport-jsonrpc`），不是 AgentScope 的 `agentscope-extensions-a2a-server` 与 `agentscope-a2a-spring-boot-starter`。差异包括：通过 `@EnableA2aServer` 显式导入配置（无自动配置、无 `META-INF/spring/...AutoConfiguration.imports`）；启动要求至少一个 `A2aAgent` Bean，否则抛 `IllegalStateException`；没有 `agentscope.a2a.server.enabled` 开关、`ReActAgent`/`ReActAgent.Builder` 来源自动选择、`AgentCardController`/`A2aJsonRpcController` 自动注册、`ServerReadyListener.postEndpointReady()`；配置前缀为 `a2a` 而非 `agentscope.a2a.server`。对现有 Spring AI/Spring MVC 业务可用，但无法按官方 Starter 方式零配置接入 AgentScope 生态。
- **当前实现**：`backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/EnableA2aServer.java:16-20`；`backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/config/A2aServerConfiguration.java:17-48`；`backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/config/A2aServerProperties.java:9-16`；`backend/agent/a2a-sdk/a2a-sdk-server/pom.xml:34-43`；`backend/agent/expressagent/src/main/java/com/dzc/expressagent/config/ExpressAgentConfig.java:21-24,39-48`；仓库内检索不到任何 `AutoConfiguration`/`AutoConfiguration.imports`/`ConditionalOn` 装配（检索范围 `../../backend/agent/a2a-sdk` 全部非 `target` 文件）。
- **官方文档/代码**：调研文档 §2 L34-35；§4.1 L120-123（Starter artifactId 为 `agentscope-a2a-spring-boot-starter`）；§4.2 L125-159；§4.3 L160-173（自动配置条件、Runner 来源、Controller、ServerReadyListener）；§4.4 L174-197；§7 L243-244。
- **可选改进方向**：若目标是 AgentScope 官方接入体验，提供 `a2a-sdk` 的 Spring Boot 自动配置模块（`AutoConfiguration.imports`、`@ConditionalOnWebApplication`、`enabled` 开关、`postEndpointReady` 生命周期事件），或提供到 `AgentScopeA2aServer` 的适配器；若坚持独立实现，则在迁移文档中明确属性/端点/启动语义差异并规划兼容层。

#### S6 [P2] AgentCard 字段与配置方式差异

- **结论与影响**：当前卡片由 Java 代码硬编码（仅业务侧 `a2a.public-url` 注入），覆盖 1.0 核心字段，但缺少官方 Starter 属性模型中的 `provider`、`documentationUrl`、`iconUrl`、`securitySchemes`、`security`、`additionalInterfaces` 等；未提供 `agentscope.a2a.server.card.*` 属性绑定；当前 well-known 输出无顶层旧字段 `url`/`protocolVersion`（仅 `supportedInterfaces` + `preferredTransport`），而调研文档 §3.2 示例仍使用 `.url(...)` 构造卡片，旧客户端/按旧字段解析的代码需转换。另外卡片名被限制为 URL 安全字符 `[A-Za-z0-9][A-Za-z0-9._-]*`（因为直接作为路径段），官方示例/属性允许 `"My Assistant"` 这类展示名，当前会在启动时拒绝。
- **当前实现**：卡片构造 `backend/agent/expressagent/src/main/java/com/dzc/expressagent/config/ExpressAgentConfig.java:51-73`；golden 快照 `backend/agent/expressagent/src/test/resources/contracts/express-agent-card.json:1-40`；名称校验 `backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/a2a/A2aAgentRegistry.java:28-50`；属性模型仅 3 项 `backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/config/A2aServerProperties.java:9-27`。
- **官方文档/代码**：调研文档 §4.4 L178-179（`card.*` 全量属性）；§3.2 L55-60（`.url(...)` 示例）；§4.3 L164-170（`AgentCardController`）。
- **可选改进方向**：增加卡片属性绑定（或独立 `A2aCardProperties`）并透传可选字段；评估是否输出兼容旧字段；为多卡片场景引入独立 `routeId`/slug，允许展示名与路由名分离；在契约测试中补充可选字段覆盖。

#### S7 [P2] SSE 帧事件名与官方 Starter 不同

- **结论与影响**：当前 `SseFormatter.formatResponseAsSSE(item, eventId)` 生成 `data:` 与 `id:` 帧，未设置 `event: jsonrpc`；调研文档描述官方 Starter 把流式响应转换为 `ServerSentEvent`（事件名 `jsonrpc`）。官方 A2A Java SDK 客户端 `JSONRPCTransport` 能解析当前帧（已有回环测试），但通用 SSE 客户端若按事件名 `jsonrpc` 过滤会收不到数据。
- **当前实现**：`backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/a2a/A2aController.java:149-160,189-199`；`backend/agent/expressagent/src/test/java/com/dzc/expressagent/A2aEndpointTest.java:215-275` 验证 `data:`/`id:` 帧。
- **官方文档/代码**：调研文档 §4.3 L171（`A2aJsonRpcController` 流式转为 `ServerSentEvent`，event 名 `jsonrpc`）。
- **可选改进方向**：确认 AgentScope 客户端是否依赖 event 名；如需要，在 `emitter.send` 前增加 `event: jsonrpc\n` 或改用 `ServerSentEvent` 输出，并补充双客户端兼容测试。

#### S8 [P2] 服务端任务存储/队列/推送/注册中心缺少可替换扩展点

- **结论与影响**：`A2aAgentRegistry.createRuntime` 直接 `new InMemoryTaskStore()`、`MainEventBus`、`InMemoryQueueManager`、`PushNotificationSender.NOOP`，未把 TaskStore、QueueManager、PushNotificationConfigStore、PushNotificationSender 或 `AgentRegistry` 暴露为 Spring Bean 注入点。任务重启即丢（README 已说明），且无法替换持久化实现或接入推送通知；官方 `AgentScopeA2aServer` 将这些列为可选组件（默认内存，可替换持久化实现；`AgentRegistry` 用于注册到 Nacos 等外部中心）。
- **当前实现**：`backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/a2a/A2aAgentRegistry.java:68-89`；`backend/agent/a2a-sdk/README.md:47`（重启任务不保留）。
- **官方文档/代码**：调研文档 §4.2 L154-159。
- **可选改进方向**：在 `A2aServerConfiguration` 中通过 `ObjectProvider` 允许业务覆盖 TaskStore/QueueManager/PushNotificationConfigStore/PushNotificationSender/AgentRegistry；保留内存默认实现；补充持久化/推送扩展文档。

#### S9 [P2] 服务端配置属性覆盖不完整

- **结论与影响**：当前仅绑定 `a2a.authorization-required`、`a2a.agent-completion-timeout-seconds`、`a2a.consumption-completion-timeout-seconds`；官方 Starter 还有 `agentscope.a2a.server.enabled`、`complete-with-message`、`require-inner-message`、`transports.jsonrpc.enabled` 以及 `card.*` 与部署地址/端口/上下文路径读取规则。当前无法通过配置关闭 A2A 服务端或 JSONRPC transport，也无法配置 `complete-with-message`/`require-inner-message` 行为。
- **当前实现**：`backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/config/A2aServerProperties.java:9-27`；装配 `backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/config/A2aServerConfiguration.java:17-48`。
- **官方文档/代码**：调研文档 §4.4 L174-181。
- **可选改进方向**：补充 `a2a.enabled`、transport 开关与剩余执行行为配置；若计划兼容官方 Starter，可按 `agentscope.a2a.server.*` 提供别名映射。

### 3.2 客户端与发现

#### C1 [P1] 客户端未使用 AgentScope `A2aAgent` / `AgentCardResolver`，无法作为 Agent 组合

- **结论与影响**：WebAgent 的 `a2a` 包只有 `A2aAgentCatalog` 接口、`A2aDelegateTool`（`ToolBase`）与 `A2aRosterMiddleware`；`A2aDelegateTool` 直接构造官方 A2A Java SDK 的 `JSONRPCTransport`，没有使用 AgentScope 的 `A2aAgent` 包装器、`FixedAgentCardResolver`、`WellKnownAgentCardResolver`、`NacosAgentCardResolver`。因此：
  - 远端 Agent 不能直接作为 AgentScope `Agent` 放进 Pipeline/MsgHub/Subagent，只能通过父模型调用工具；
  - 没有 `A2aAgent.call(...)` 的 artifacts/状态消息契约，客户端行为由自研 `toResult`/`StreamingCollector` 决定；
  - 静态卡片和 well-known 发现不可用（见 C3）。
- **当前实现**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2a/A2aDelegateTool.java:49-83,121-148`；`backend/agent/webagent/src/main/java/com/dzc/webagent/a2a/A2aAgentCatalog.java:8-16`；装配 `backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:129-158`；依赖 `backend/agent/webagent/pom.xml:153-168`（只引入 `a2a-sdk-nacos` 与 `a2a-java-sdk-client-transport-jsonrpc`）。
- **官方文档/代码**：调研文档 §2 L34；§3.1 L41-49；§3.2 L51-70；§3.3 L72-93；§3.4 L95-107；§3.5 L109-117。
- **可选改进方向**：用 `A2aAgent` 包装远端 Agent（或提供薄适配层），保留 `a2a_delegate` 作为模型工具；补充 `FixedAgentCardResolver`/`WellKnownAgentCardResolver`/`NacosAgentCardResolver` 三选一路由配置；若坚持自研，整理与 `A2aAgent.call` 的语义对照文档。

#### C2 [P2] 客户端任务状态/元数据语义与官方不一致

- **结论与影响**：官方 `A2aAgent.call()`：已完成任务优先返回输出 artifacts，无 artifacts 返回最终状态消息；非流式响应任务仍为 `SUBMITTED`/`WORKING` 时抛 `IllegalStateException`（不轮询）；`INPUT_REQUIRED`/`AUTH_REQUIRED` 任务返回状态消息并带 `_agentscope_a2a_task_id`、`_agentscope_a2a_task_state` 元数据，远端任务保持开放。当前 `A2aDelegateTool` 对所有非 `COMPLETED` 状态统一返回中文错误文本（如“远端要求补充输入，本工具暂不支持多轮”），不暴露任务 id/state，也不保留开放任务；阻塞/流式都不轮询（这一点与官方一致），但调用方无法据此续接或定位任务。另外当前不传递 `contextId`/`taskId`（测试明确断言报文不含这些字段）。
- **当前实现**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2a/A2aDelegateTool.java:135-139,150-177,323-362`；测试 `backend/agent/webagent/src/test/java/com/dzc/webagent/a2a/A2aDelegateToolTest.java:142-154,235-242`；expressagent 明确不做多轮 `contextId` 续接：`backend/agent/expressagent/README.md:101-103`。
- **官方文档/代码**：调研文档 §3.5 L111-117。
- **可选改进方向**：返回结构化元数据（含远端 taskId/state）或将状态消息透传给模型；为需要补充输入/认证的任务提供后续工具或用户确认流程；评估多轮 `contextId/taskId` 透传能力。

#### C3 [P2] 客户端仅支持 Nacos 发现，缺少直接卡片/well-known 静态发现

- **结论与影响**：当前调用方只能通过 `NacosAgentCatalog` 获取远端名单；`NACOS_SERVER_ADDR` 为空时目录禁用、`a2a_delegate` 与名单中间件不注册（`AgentConfig` 按 `isEnabled()` 判断）。官方提供三种客户端接入方式：直接传入 `AgentCard`、`WellKnownAgentCardResolver`、`NacosAgentCardResolver`。当前无法在没有 Nacos 的环境下对接已知 HTTP 端点，也无法按官方方式使用 well-known 自动发现。
- **当前实现**：`backend/agent/webagent/src/main/java/com/dzc/webagent/config/NacosConfig.java:10-13`；`backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:135-137,154-158`；`backend/agent/webagent/src/main/resources/application.yml:100-112`；目录接口 `backend/agent/webagent/src/main/java/com/dzc/webagent/a2a/A2aAgentCatalog.java:8-16`。
- **官方文档/代码**：调研文档 §3.2 L51-70、§3.3 L72-93、§3.4 L95-107。
- **可选改进方向**：增加配置化静态 Agent 列表（url + 可选 agentCard/相对 card 路径）与 well-known 解析器，作为 Nacos 不可用/本地开发时的发现来源；保持工具入参仍只接受登记名，出站地址由服务端配置决定。

#### C4 [P2] 流式通道 `metadata.channel` 是当前自定义约定，非官方文档契约

- **结论与影响**：当前服务端按 `reasoning`/`answer` 两个通道分别生成 artifact，并把 `{"channel":"reasoning|answer"}` 写入 `artifact.metadata`；WebAgent 客户端据此拆分思考/正文并透传 `a2a.progress` 自定义事件，未带 `channel` 的 artifact 默认归为 `answer`。官方调研文档只描述 artifacts 的返回，未定义 `metadata.channel` 约定。与外部 Agent 互操作时，若对方把思考放进普通正文或使用其他字段，当前客户端可能把思考混入最终回答；反之对方忽略 metadata 也无害。该约定本身是当前实现的额外能力，需显式文档化。
- **当前实现**：`backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/a2a/A2aExecutor.java:83-115`；`backend/agent/webagent/src/main/java/com/dzc/webagent/a2a/A2aDelegateTool.java:52-57,188-321,288-307`；`backend/agent/expressagent/README.md:86-88`。
- **官方文档/代码**：调研文档 §3.5 L113（返回 artifacts）、§4.2 L144（`A2aExecutor` 业务执行，未提及 channel 元数据）。
- **可选改进方向**：在协议适配层保留 `channel` 约定并在 README/卡片中说明；对外部 Agent 增加基于内容/标准字段的降级策略（无法识别时只取正文）；后续如需与 AgentScope 官方 `A2aAgent` 互通，验证其对 metadata 的处理。

#### C5 [P2] 客户端错误、截断与输入约束为本地收敛行为

- **结论与影响**：当前工具只接受 `agent`+`task` 两个非空参数（拒绝额外参数如 url，防模型指定出站地址），结果统一加 `"agent："` 前缀，超过 2000 字符截断并追加“（已截断）”；异常统一转为中文受控文案，不把底层异常/远端细节返回给主模型。这些是有意的安全/体验收敛，但与官方 `A2aAgent` 返回 `Msg`/抛异常的直接语义不同；调用方也无法拿到完整原文或 HTTP/JSON-RPC 错误详情。
- **当前实现**：`backend/agent/webagent/src/main/java/com/dzc/webagent/a2a/A2aDelegateTool.java:58-60,90-118,180-185,323-376`；测试 `backend/agent/webagent/src/test/java/com/dzc/webagent/a2a/A2aDelegateToolTest.java:244-269`。
- **官方文档/代码**：调研文档 §3.5 L109-117；§3.2 L62-68（`A2aAgent.call` 返回 `Msg`）。
- **可选改进方向**：将截断上限、前缀、错误详细级别做成配置；在日志/指标中保留原始错误与 taskId；为自动化编排场景提供返回原始 `Msg`/artifact 的 API，而不只服务主模型。

### 3.3 Nacos 注册与发现

#### N1 [P1] Nacos 接入未使用 AgentScope 官方扩展/Starter，配置与默认开关不兼容

- **结论与影响**：当前使用自研 `a2a-sdk-nacos`（`NacosClientFactory`/`NacosRegistry`/`NacosAgentRegistrar`/`NacosAgentCatalog`）直接调用 Nacos Client `AiFactory.createAiService`，不是 `agentscope-extensions-nacos-a2a` 的 `NacosAgentRegistry`/`NacosAgentCardResolver`，也不是 `agentscope-nacos-spring-boot-starter`。差异：
  - 配置前缀 `a2a.nacos.*`，官方 Starter 为 `agentscope.a2a.nacos.*`；
  - 当前 `server-addr` 非空即启用注册/发现（空则禁用），官方 Nacos Starter 需显式 `agentscope.a2a.nacos.enabled=true`（默认 `false`）；
  - 当前用 `@EnableNacosA2aRegistry` / `@EnableNacosA2aDiscovery` 两个注解显式装配；官方 Starter 自动提供 `AgentCardResolver`/`AgentRegistry` Bean 并支持 `registry.*`、`discovery.enabled` 子配置。
- **当前实现**：`backend/agent/a2a-sdk/a2a-sdk-nacos/src/main/java/com/dzc/a2a/nacos/config/NacosRegistryProperties.java:9-37`；`backend/agent/a2a-sdk/a2a-sdk-nacos/src/main/java/com/dzc/a2a/nacos/config/EnableNacosA2aRegistry.java:15-20`；`backend/agent/a2a-sdk/a2a-sdk-nacos/src/main/java/com/dzc/a2a/nacos/config/EnableNacosA2aDiscovery.java:11-17`；`backend/agent/expressagent/src/main/resources/application.yml:23-38`；`backend/agent/webagent/src/main/resources/application.yml:100-112`；依赖 `backend/agent/expressagent/pom.xml:43-55`。
- **官方文档/代码**：调研文档 §3.4 L95-107（NacosAgentCardResolver + Starter Bean）；§5.1 L201-206；§5.2 L207-230（`agentscope.a2a.nacos.enabled` 默认 false、`registry.*`/`discovery.enabled` 子配置）；§7 L247。
- **可选改进方向**：如需与 AgentScope 生态对齐，统一配置前缀/开关语义并增加自动配置；若保留自研实现，在文档中列出与官方配置的映射表，并提供可选兼容层（同时接受 `agentscope.a2a.nacos.*` 或 `enabled` 显式开关）。

#### N2 [P2] Nacos 注册来源、生命周期与失败语义差异

- **结论与影响**：当前 `NacosRegistryConfiguration` 收集容器内全部 `AgentCard` Bean 交给 `NacosRegistry`；`A2aServerConfiguration` 收集全部 `A2aAgent` Bean。两者不是同一集合：如果存在仅声明 `AgentCard` 而未绑定 `A2aAgent` 的 Bean，Nacos 会注册一张没有本地服务端点的卡片（发现方会拿到不可达地址）。注册在 `ApplicationRunner.run()` 中执行，停机 `@PreDestroy` 逐张注销后关闭客户端；单张注册失败只记录 error、不阻断启动，单张注销失败只 warn。官方概念是通过 `AgentRegistry` 注入 `AgentScopeA2aServer`，并在 Web 服务就绪后调用 `postEndpointReady()` 触发注册。
- **当前实现**：`backend/agent/a2a-sdk/a2a-sdk-nacos/src/main/java/com/dzc/a2a/nacos/config/NacosRegistryConfiguration.java:17-24`；`backend/agent/a2a-sdk/a2a-sdk-nacos/src/main/java/com/dzc/a2a/nacos/registry/NacosRegistry.java:27-50`；`backend/agent/a2a-sdk/a2a-sdk-nacos/src/main/java/com/dzc/a2a/nacos/registry/NacosAgentRegistrar.java:33-68,70-92`；`backend/agent/a2a-sdk/README.md:90-93`。
- **官方文档/代码**：调研文档 §4.2 L144,154-159（`postEndpointReady()` 与 `AgentRegistry`）；§5.1 L205（`NacosAgentRegistry` 注入 `AgentScopeA2aServer` 自动注册）；§7 L243。
- **可选改进方向**：从已绑定的 `A2aAgent` 定义派生 Nacos 注册清单（或校验 `AgentCard` Bean 与 `A2aAgent` 一一对应）；提供严格模式将注册失败升级为启动失败；将注册触发点与 Web 就绪事件对齐（如 `ApplicationReadyEvent`/`ServletWebServerInitializedEvent`）。

#### N3 [P2] Nacos 发现目录为自研增强实现，字段映射有损

- **结论与影响**：`NacosAgentCatalog` 实现 5 分钟 TTL 懒刷新、启动预热、分页搜索（`protocolsAny=["a2a"]`、`pageSize=100`）、逐条 `getAgentCard`、`NOT_FOUND` 跳过、协议版本仅允许 `1.0`/`1.0.x`、仅 `JSONRPC` 绑定、出站 URL 白名单（https 任意主机；http 仅回环；禁止 userInfo/query/fragment）、刷新失败沿用旧快照、从未成功过则抛 `A2aCatalogException`。这些是当前实现的额外能力/主动收敛，比调研文档描述的 Nacos `NacosAgentCardResolver` 更严格。缺点是 `filterSupportedCard` 组装 `AgentCard` 时只映射 `name/description/version/capabilities/defaultInputModes/defaultOutputModes/skills/supportedInterfaces`，会丢弃 Nacos 卡片中的 `provider`、`documentationUrl`、`iconUrl`、`securitySchemes`、`security` 等字段；同时 0.3/其他协议接口被过滤，宿主不会看到。HTTP 非回环地址也会被过滤（跨主机本地网络地址无法发现）。
- **当前实现**：`backend/agent/a2a-sdk/a2a-sdk-nacos/src/main/java/com/dzc/a2a/nacos/discovery/NacosAgentCatalog.java:47-50,68-84,101-150,167-231`（字段映射 190-205、白名单 209-231）；`backend/agent/expressagent/src/test/java/com/dzc/expressagent/AgentCardContractTest.java:54-75`；过滤单测 `backend/agent/webagent/src/test/java/com/dzc/webagent/a2a/A2aDelegateToolTest.java:288-301`。
- **官方文档/代码**：调研文档 §3.4 L95-107；§5.1 L203-204（`NacosAgentCardResolver` 按名解析）。Nacos AgentScope 扩展内部 TTL/过滤/白名单细节调研文档未给出，**需人工确认**；当前行为属于明确的额外收敛。
- **可选改进方向**：补全 Nacos→AgentCard 的可选字段映射；将协议版本白名单、回环限制（开发/生产 profile）、TTL 做成配置；评估是否需要支持多协议或仅记录被过滤原因；补充 Nacos 目录的独立单测与指标。

#### N4 [P2] Nacos 不可用/未配置时的降级行为是当前自定义策略

- **结论与影响**：当前 `NacosAgentCatalog.isEnabled()` 由 `server-addr` 是否配置决定；未配置时 `snapshot()` 返回空表，WebAgent 不注册 `a2a_delegate` 与名单中间件；ExpressAgent 跳过注册保持本地直连。配置了地址但首次读取失败时，`snapshot()` 抛 `A2aCatalogException`，`A2aRosterMiddleware` 捕获后渲染占位提示“不要调用 a2a_delegate”，`A2aDelegateTool` 亦返回“远端名单暂时不可用”。官方 Nacos Starter 默认关闭、显式开启；mastercontrol 则相反（Nacos 必填，启动失败）。当前降级对可用性友好，但与官方默认开关语义不同。
- **当前实现**：`backend/agent/a2a-sdk/a2a-sdk-nacos/src/main/java/com/dzc/a2a/nacos/config/NacosDiscoveryConfiguration.java:12-20`；`backend/agent/a2a-sdk/a2a-sdk-nacos/src/main/java/com/dzc/a2a/nacos/discovery/NacosAgentCatalog.java:68-99`；`backend/agent/webagent/src/main/java/com/dzc/webagent/a2a/A2aRosterMiddleware.java:35-44`；`backend/agent/webagent/src/main/java/com/dzc/webagent/a2a/A2aDelegateTool.java:121-134`。
- **官方文档/代码**：调研文档 §5.2 L226-229（`agentscope.a2a.nacos.enabled` 默认 false）；§7 L247。
- **可选改进方向**：在文档中明确 webagent/expressagent/mastercontrol 三套启用/失败矩阵；增加健康检查/指标区分“未配置”“连接失败”“空名单”；必要时提供严格模式（Nacos 不可用则启动失败）。

### 3.4 其它模块

#### X1 [P2] mastercontrol：直接官方 SDK + 多协议支持 + 强制 Nacos + well-known base URL 推导

- **结论与影响**：`../../backend/mastercontrol` 使用 Spring AI Agent，不是 AgentScope；A2A 客户端直接依赖官方 A2A Java SDK：`0.2.5`（`io.github.a2asdk:a2a-java-sdk-client`）、`0.3`（`a2a-java-sdk-compat-0.3-client`）、`1.0`（`a2a-java-sdk-client` + `a2a-java-sdk-client-transport-jsonrpc`）。它要求 `NACOS_SERVER_ADDR` 必填且启动发现为空即启动失败；`NacosCardMapper` 把接口 URL 末尾的 `/a2a` 去掉得到 base URL，再由 `A2A.getAgentCard(baseUrl)` 走 well-known 读取卡片。对当前 `expressagent` 的 `/agents/express-agent/a2a`，去掉 `/a2a` 后得到 `/agents/express-agent`，恰好能命中嵌套 well-known；但若端点路径不是以 `/a2a` 结尾，`baseUrl` 会被剥离整个 path 变成根路径，可能找不到卡片。该实现与调研文档官方客户端方式（AgentScope `A2aAgent` + resolver）不同，但属于另一套演示/参考工程。
- **当前实现**：`backend/mastercontrol/README.md:9-17,44-53,104-127`；`backend/mastercontrol/pom.xml:22-24,54-76`；`backend/mastercontrol/src/main/java/com/dzc/mastercontrol/a2a/RemoteAgentRegistry.java:25-39`；`backend/mastercontrol/src/main/java/com/dzc/mastercontrol/a2a/RemoteAgentClient100.java:41-42,50-106`；`backend/mastercontrol/src/main/java/com/dzc/mastercontrol/a2a/NacosAgentCatalog.java:40-59,90-111`；`backend/mastercontrol/src/main/java/com/dzc/mastercontrol/a2a/NacosCardMapper.java:87-128`。
- **官方文档/代码**：调研文档 §3.2-3.4 L51-107（官方客户端三种发现方式）；§1 L24（v1 文档完整示例）。mastercontrol 自身无 AgentScope 依赖，属于仓库内独立实现，**不在 AgentScope 实现对齐的直接范围内**。
- **可选改进方向**：若保留 mastercontrol，建议直接使用 Nacos 卡片中的接口 URL 构造客户端（或像 WebAgent 一样不依赖 well-known 二次发现），避免端点路径不是 `/a2a` 时推导失败；同时明确其 0.2.5/0.3/1.0 支持是当前仓库额外能力，与 AgentScope 2.0.5 仅关注 1.0 的路径不同。

#### X2 [P2] a2a-agents：三协议基座与根路径 1.0 端点

- **结论与影响**：`../../backend/a2a-agents` 是另一组参考实现：三个独立 Agent（`order-agent`/`express-agent`/`meeting-room-agent`）支持 `a2a.protocol` 切换 `0.2.5`/`0.3`/`1.0`；1.0 基座提供根路径 `GET /.well-known/agent-card.json` 和 `POST /a2a`，与 `a2a-sdk-server` 的 `/agents/{agentId}/...` 路由不同，也佐证了 S1 中根路径发现的差异。其 1.0 控制器同样只放行 `SendMessage`/`SendStreamingMessage`（方法白名单模式与 `a2a-sdk-server` 相同）。
- **当前实现**：`backend/a2a-agents/README.md:3,18-20,47,104-110`；`backend/a2a-agents/a2a-protocol-100/src/main/java/com/dzc/a2aagents/protocol100/A2a100Controller.java:55-60`；协议基座注册 `backend/a2a-agents/a2a-agent-registry/src/main/java/com/dzc/a2aagents/registry/NacosAgentRegistrar.java:64-65,83`。
- **官方文档/代码**：调研文档 §2 L34-35（服务端由 Web 框架暴露 endpoint，`AgentScopeA2aServer` 自身不监听端口）；§4.3 L170-171（官方 Starter 根路径端点）。
- **可选改进方向**：与 `a2a-sdk-server` 统一端点和能力矩阵，或在 README 中明确两套实现各自的定位/差异；若后续统一，可把 `a2a-agents` 的根路径 1.0 控制器作为 S1 修复参考。

#### X3 [P2] meetingroom 未暴露 A2A，仅作为 WebAgent 进程内子 Agent

- **结论与影响**：`../../backend/agent/meetingroom` 只包含会议室 DTO/模型/仓库/服务与四个 AgentScope `ToolBase` 工具，没有 Spring 依赖、没有 `AgentCard`/`A2aAgent`/Nacos/HTTP Controller（在模块 `src` 与 `pom.xml` 检索 `a2a|AgentCard|Nacos` 无结果）。它通过 `MeetingRoomAssistant` 以 AgentScope 子 Agent 形态运行在 WebAgent 进程内，并由 `MeetingRoomDelegationTool` 装饰 `agent_spawn`/`agent_send` 实现跨会话续接；独立的 A2A 会议室服务只在 `backend/a2a-agents/meeting-room-agent`（1.0 协议示例）中存在。因此会议室外参会者无法通过 A2A 直接调用 `backend/agent/meetingroom`。
- **当前实现**：`backend/agent/meetingroom/pom.xml:16-58`；`backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:105-112,151`；`backend/agent/webagent/src/main/java/com/dzc/webagent/config/MeetingRoomAssistant.java:44-88`；`backend/agent/webagent/src/main/java/com/dzc/webagent/config/MeetingRoomDelegationTool.java:31-38`；对照 A2A 示例 `backend/a2a-agents/README.md:9`。
- **官方文档/代码**：调研文档 §4.2 L125-159（把本地 ReActAgent/业务 Agent 暴露为 A2A Server 的官方路径）；§4.3（Starter 自动装配）。
- **可选改进方向**：如业务需要，新增一个会议室 A2A 模块：实现 `AgentStreamHandler`（封装 `MeetingRoomService` 或复用现有工具）并声明 `AgentCard`/`A2aAgent` Bean，复用 `a2a-sdk-server`；否则在文档中明确“仅进程内子 Agent、非 A2A 服务端”。

#### X4 [P2] WebAgent 自身未暴露 A2A 服务端

- **结论与影响**：WebAgent 只有 A2A 发现与客户端调用能力（依赖 `a2a-sdk-core`、`a2a-sdk-nacos`、`a2a-java-sdk-client-transport-jsonrpc`），未引入 `a2a-sdk-server`，也无 `@EnableA2aServer`、`AgentCard` 或 card 端点，因此 WebAgent 不能作为其它 A2A Agent 的被委派目标。调研文档展示的是把 AgentScope ReActAgent 通过 Starter/手动 Server 暴露为 A2A 服务端；若期望 AgentScope 总控/子 Agent 对外可被委派，需要补服务端装配。
- **当前实现**：`backend/agent/webagent/pom.xml:153-168`；`backend/agent/webagent/src/main/java/com/dzc/webagent/config/AgentConfig.java:135-158`；`../../backend/agent/webagent/src/main/resources/application.yml` 无 A2A 服务端配置（仅 100-112 的 Nacos 发现配置）。
- **官方文档/代码**：调研文档 §4.2 L125-159；§4.3 L160-173；§7 L243-244。
- **可选改进方向**：若需要对外委派 WebAgent，引入 `a2a-sdk-server`（或 AgentScope Starter），为 `HarnessAgent`/`ReActAgent` 编写 `AgentStreamHandler` 适配与 `AgentCard`，并注意与现有 Sa-Token/AG-UI 端点的路径、鉴权隔离。

### 3.5 文档与测试

#### T1 [P2] 测试覆盖：主路径较全，但关键差异项缺少自动化

- **现有覆盖**：
  - `a2a-sdk-server`：`A2aAgentRegistryTest`（多卡片名解析/重名/非法名称，`backend/agent/a2a-sdk/a2a-sdk-server/src/test/java/com/dzc/a2a/server/a2a/A2aAgentRegistryTest.java:37-69`）；`A2aControllerTest`（多卡片卡片/阻塞消息路由与未知 Agent 404，`.../A2aControllerTest.java:43-77`）。
  - `a2a-sdk-nacos`：`NacosAgentRegistrarTest`（端点推导、默认端口/路径、重名、多卡注册/注销，`backend/agent/a2a-sdk/a2a-sdk-nacos/src/test/java/com/dzc/a2a/nacos/registry/NacosAgentRegistrarTest.java:25-90`）。
  - `expressagent`：`A2aEndpointTest`（卡片声明、官方 SDK 阻塞/流式回环、裸 SSE 帧、`append` 语义、未知方法/坏报文/非法参数/协议版本错误、`nacosStoredCardDrivesOfficialSdkClient` 默认跳过，`backend/agent/expressagent/src/test/java/com/dzc/expressagent/A2aEndpointTest.java:121-417`）；`AgentCardContractTest`（SDK 校验、golden、Nacos 语义一致，`.../AgentCardContractTest.java:36-75`）。
  - `webagent`：`A2aDelegateToolTest`（AG-UI 回环、流式进度、agent 消息、未完成任务、截断、非法参数/未知 agent/空名单、名单中间件、Nacos 过滤，`backend/agent/webagent/src/test/java/com/dzc/webagent/a2a/A2aDelegateToolTest.java:116-301`）。
- **缺口**：
  - 服务端取消/中断：无 `CancelTask`/断连传播测试（当前方法被拒，无法测）；
  - 鉴权：无认证/授权测试；
  - `a2a-sdk-nacos` 的 `NacosAgentCatalog` 没有独立单测（`filterSupportedCard`/白名单仅由 WebAgent 测试间接覆盖），也无真实 Nacos 自动化（`nacosStoredCardDrivesOfficialSdkClient` 需显式 `-Dexpressagent.nacos.it=true`）；
  - 无 AgentScope 2.0.5 `A2aAgent`/`NacosAgentCardResolver`/`WellKnownAgentCardResolver` 对当前服务端的互操作测试；
  - 无 SSE 断连后业务线程是否停止的测试、`postEndpointReady`/注册时序测试；
  - mastercontrol 测试均为本地模拟（`RemoteAgentClientProtocolTest`/`NacosCardMapperTest`/`RemoteAgentRegistryTest`/`GraphControllerTest`），无真实 Nacos 闭环默认运行。
- **官方文档/代码**：调研文档 §3.5 L109-117（客户端行为验收点）；§4.3 L160-173（Starter 行为）；§7 L241-247。
- **可选改进方向**：为 S1/S2/S3/S4 补协议级集成测试；为 Nacos 目录补纯函数单测；增加一个 AgentScope 客户端对当前服务端的兼容性测试（可使用反射/测试依赖，不必引入运行时依赖）；CI 可选启用 Nacos 真实契约测试。

#### O1 [P2] 官方调研文档自身记录的不一致（官方文档 vs 官方源码）

调研文档 §6 L231-239 已列出以下 5 处，当前实现参考官方 API 时需以 v2.0.5 源码为准，不能直接照抄 v2 文档片段：

| 官方文档写法 | v2.0.5 实际代码 | 调研文档引用 |
| --- | --- | --- |
| `new WellKnownAgentCardResolver(url, path, headers)` | 构造函数 private，需 `WellKnownAgentCardResolver.builder().baseUrl(...).build()` | 调研文档 §6 L235；§3.3 L72-93 |
| `AgentScopeA2aServer.builder().agentBuilder(agentBuilder)` | 静态工厂 `AgentScopeA2aServer.builder(ReActAgent.Builder)`，无实例 `agentBuilder(...)` | 调研文档 §6 L236；§4.2 L127-152 |
| `.transportProperties(new JsonRpcTransportProperties())` | 实例方法 `.withTransport(TransportProperties)` | 调研文档 §6 L237；§4.2 L134-138 |
| Starter artifactId 文档称 `agentscope-spring-boot-starter-a2a-server` | 实际 `agentscope-a2a-spring-boot-starter` | 调研文档 §6 L238；§4.1 L123 |
| 文档链接到 `/v2/zh/docs/quickstart` 查看 A2A | v2 quickstart 无 A2A 章节，完整示例主要在 v1 文档 | 调研文档 §6 L239 |

#### O2 [P2] 当前仓库文档/注释与实现的小偏差

- **过期链接**：`backend/agent/expressagent/README.md:5` 引用 `../webagent/docs/specs/2026-12-22-a2a-1.0-design.md`，`backend/agent/expressagent/README.md:76` 引用 `backend/agent/webagent/docs/specs/2026-12-22-a2a-delegate-tool-design.md`；实测 `backend/agent/webagent/docs` 目录不存在（检索 `../../backend/agent/webagent` 非 `target` 目录）。
- **测试注释与实现不符**：`backend/agent/a2a-sdk/a2a-sdk-server/src/test/java/com/dzc/a2a/server/a2a/A2aAgentRegistryTest.java:22` 类注释写“单卡片走根路径，多卡片按卡片名解析”，但实现和测试只有多卡片模式，没有单卡片根路径模式（与 S1 相关）。
- **实现文档中的命名**：`backend/agent/a2a-sdk/a2a-sdk-server/src/main/java/com/dzc/a2a/server/a2a/A2aAgent.java:12` 的 `com.dzc.a2a.server.a2a.A2aAgent` 是本地 record，不是 AgentScope `A2aAgent`，阅读文档时需注意同名不同物；README/ARCHITECTURE 已说明其职责，但可直接标注与官方同名类的关系。
- **检索不到的官方接入**：`../../backend/agent/a2a-sdk` 全部非 `target` 文件中没有 `io.agentscope` 依赖或引用；`backend/agent/webagent` 仅 AgentScope core/harness/AG-UI 等依赖，A2A 客户端走官方 A2A Java SDK。这是当前架构事实，不是文档错误，但应在总报告中明确“当前 A2A 实现不是 AgentScope 官方 A2A 扩展路线”。

## 4. 按优先级排序的改进清单

| 优先级 | 编号 | 改进项（方案，不改代码） |
| --- | --- | --- |
| **P0** | S1 | 增加标准 `GET /.well-known/agent-card.json` 发现入口（单 Agent 根路径；多 Agent 保留前缀路径或按 Host/配置选择），并统一卡片 `supportedInterfaces`、Nacos 端点与路由。 |
| **P1** | S2 | 补齐 A2A 任务生命周期方法：至少放行 `GetTask`、`CancelTask`、`SubscribeToTask`，将 `CancelTask` 接到 `A2aExecutor.cancel`；评估 `ListTasks`、推送配置、扩展卡片。 |
| **P1** | S3 | 在 `AgentStreamHandler` 增加取消/中断机制，SSE 断连与 `CancelTask` 都能停止业务执行；客户端超时/取消关闭 SSE 并尽力取消远端任务。 |
| **P1** | S4 | 引入 A2A 鉴权与安全声明：非回环部署默认 fail-closed，提供 `TaskAuthorizationProvider`/API Key/Bearer 方案，卡片输出 `securitySchemes/security`。 |
| **P1** | S5 | 明确 AgentScope 栈策略：提供 `a2a-sdk-server` 自动配置/`AgentScopeA2aServer` 适配层，或正式文档化当前 `@EnableA2aServer` 与官方 Starter 的差异；对齐 `enabled`/`postEndpointReady`。 |
| **P1** | C1/C3 | 客户端优先采用/封装 `A2aAgent` + `AgentCardResolver`，补齐直接卡片、well-known、Nacos 三种发现方式；保留 `a2a_delegate` 作为模型工具适配。 |
| **P1** | N1 | Nacos 配置与开关对齐官方 Starter（`agentscope.a2a.nacos.*`/`enabled`），或提供双向兼容配置与自动装配；保留当前空地址禁用/降级语义时需明确文档。 |
| **P2** | S6 | 卡片字段配置化：支持 `provider`、`documentationUrl`、`iconUrl`、`securitySchemes`、`security`、`additionalInterfaces`；评估旧字段 `url`/`protocolVersion` 兼容输出；分离路由 ID 与展示名。 |
| **P2** | S7 | 核对并（如需要）增加 SSE `event: jsonrpc` 事件名，补通用 SSE 客户端测试。 |
| **P2** | S8 | 暴露 TaskStore/QueueManager/PushNotificationConfigStore/PushNotificationSender/AgentRegistry 注入点，保留内存默认实现。 |
| **P2** | S9 | 补 `a2a.enabled`、transport 开关、`complete-with-message`、`require-inner-message` 等配置；规划与官方属性别名。 |
| **P2** | C2/C4/C5 | 客户端补齐任务元数据（`_agentscope_a2a_task_id`/`state`）、`INPUT_REQUIRED`/`AUTH_REQUIRED` 处理；文档化 `channel` 约定；截断/错误详细级别可配置。 |
| **P2** | N2/N3/N4 | Nacos 注册从已绑定 `A2aAgent` 派生并校验；补全 Nacos 卡片字段映射；版本/白名单/TTL 可配置；增加健康指标与降级矩阵文档。 |
| **P2** | X1/X2/X3/X4 | 统一/说明 mastercontrol、a2a-agents、meetingroom、webagent 的 A2A 角色；如业务需要，为 meetingroom/webagent 补 A2A 服务端适配；修正 mastercontrol baseUrl 推导对非 `/a2a` 路径的假设。 |
| **P2** | T1/O1/O2 | 补齐 S1-S4 协议级测试、Nacos 目录单测、AgentScope 客户端互操作测试；更新过期文档链接与测试注释。 |

## 5. 附：核查范围与未覆盖项

### 5.1 已阅读/核查范围

- 调研文档：`agentscope-java-v2.0.5-A2A-官方示例.md` 全文（L1-L247）。
- `../../backend/agent/a2a-sdk`：`README.md`、`EXAMPLE.md`、根 `pom.xml`、`a2a-sdk-core`（pom、ARCHITECTURE、全部 Java）、`a2a-sdk-server`（pom、ARCHITECTURE、全部 main Java、测试、`META-INF/services`）、`a2a-sdk-nacos`（pom、ARCHITECTURE、全部 main Java、`NacosAgentRegistrarTest`）。
- `../../backend/agent/expressagent`：`README.md`、`pom.xml`、`application.yml`、`ExpressAgentApplication.java`、`ExpressAgentConfig.java`、`A2aEndpointTest.java`、`AgentCardContractTest.java`、`contracts/express-agent-card.json`（并抽查 `ExpressAgentHandler`/`ExpressTools` 相关测试覆盖描述）。
- `../../backend/agent/webagent`：`a2a` 包全部 3 个类、`NacosConfig.java`、`AgentConfig.java`、`MeetingRoomAssistant.java`、`MeetingRoomDelegationTool.java`、`pom.xml`、`application.yml`、`A2aDelegateToolTest.java`（其余业务代码未逐行审阅）。
- `../../backend/agent/meetingroom`：`pom.xml` 及对 `src` 全量检索 `a2a|A2A|AgentCard|Nacos`（无结果）；未逐行业务工具。
- `../../backend/mastercontrol`：`README.md`、`pom.xml`、`application.yml`、`a2a` 包全部类、`config/MasterControlNacosProperties.java`、`agent/A2aDelegateTool.java`；抽查 0.2.5/0.3 客户端与测试文件清单，未逐行审阅所有 mastercontrol 测试/图编排代码。
- `../../backend/a2a-agents`：`README.md`、1.0 控制器、Nacos 注册器/卡片工厂关键片段；未逐行审阅 0.2.5/0.3 基座全部代码。
- 官方 A2A Java SDK 1.5.1.Final 本机 `~/.m2` 源码：`JSONRPCHandler`、`A2AMethods`、`AgentCard`、`ServerCallContext`、`A2A.getAgentCard`，用于确认方法集、well-known 默认路径与字段。
- 忽略所有 `target/` 与 `logs/`；未修改任何业务代码/配置/其他文档；未执行 `mvn`/`npm` 构建或测试。

### 5.2 未覆盖/需人工确认

1. **AgentScope 2.0.5 源码内部实现细节未直接核实**：`NacosAgentRegistry`/`NacosAgentCardResolver` 的注册类型、失败语义、缓存/TTL、`AgentScopeA2aServer.postEndpointReady()` 内部行为、`A2aAgent` 的具体传输选择与取消实现，报告仅依据调研文档 §3-§5 的描述；如需逐行对齐，需直接拉取 `agentscope-java v2.0.5` 源码核对。
2. **AgentScope `AgentCard` 实际字段集合**：调研文档 §3.2 使用 `.url(...)` 构造客户端卡片，而当前 `org.a2aproject.sdk.spec.AgentCard` 1.5.1 同时保留 `supportedInterfaces` 和可选旧字段 `url`/`preferredTransport`；AgentScope 的 `AgentCard` 是否与其完全同源、well-known JSON 缺少顶层 `url`/`protocolVersion` 是否影响 AgentScope 客户端，**需人工确认**。
3. **AgentScope 客户端对 SSE `event:` 名、`A2A-Version` 请求头、`metadata.channel` 的具体处理**：报告依据调研文档 §3.5 与当前 SDK 客户端测试推断；未实际运行 AgentScope `A2aAgent` 对当前 ExpressAgent 的端到端测试。
4. **真实 Nacos 闭环**：`expressagent` 的 `nacosStoredCardDrivesOfficialSdkClient` 默认跳过（需 `-Dexpressagent.nacos.it=true` 与本机 Nacos 3.3.1/独立命名空间）；当前报告未验证真实 Nacos 注册/发现时序与字段归一化。
5. **mastercontrol 0.2.5/0.3 客户端与 `a2a-agents` 全部模块**：仅抽查协议分发、卡片映射与 1.0 控制器片段，未逐行审阅全部协议适配与测试；其真实跨版本互操作需运行时验证。
6. **前端 AG-UI A2A 进度适配**：仓库存在 `../../frontend/agent/src/adapters/agui/a2a-progress.ts` 等前端文件，但任务范围聚焦后端 A2A 实现与官方文档差异，未纳入本报告逐项核查。
7. **性能/并发/长连接资源**：未做压测、SSE 断连资源回收验证、虚拟线程池/事件总线背压分析；相关风险仅在 S3/S8 中基于代码路径标注。
