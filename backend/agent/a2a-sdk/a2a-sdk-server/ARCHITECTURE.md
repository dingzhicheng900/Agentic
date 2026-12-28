# a2a-sdk-server 架构设计说明

> 本文档仅供人类阅读，用于理解 `a2a-sdk-server` 的定位、结构、运行时流程与设计取舍，不参与编译和运行，也不作为 AI 编程代理的上下文指令。工程接入步骤见上级目录的 [README.md](../README.md)。

## 1. 模块定位

`a2a-sdk-server` 是 `a2a-sdk` 中的 **A2A 1.0 服务端协议基座**：把官方 A2A Java SDK 的 JSON-RPC/SSE 服务端装配、执行器与报文处理收敛为可复用的 Spring 自动装配，业务模块只需声明「卡片 + 业务处理器」的绑定。

| 项目 | 约定 |
| --- | --- |
| Maven 坐标 | `com.dzc:a2a-sdk-server` |
| 包名 | `com.dzc.a2a.server` |
| 主要依赖 | `a2a-sdk-core`、`spring-boot-starter`、`spring-webmvc`、官方 A2A SDK（`server-common`、`transport-jsonrpc`）、Lombok（provided） |
| 协议范围 | 只做 A2A 1.0.x，传输只提供 JSONRPC（阻塞 + SSE 流式） |
| 配置前缀 | `a2a` |
| 暴露端点 | `/agents/{agentId}/.well-known/agent-card.json`、`/agents/{agentId}/a2a` |

一个应用可以同时暴露多个 Agent（多张卡片）：每个 Agent 绑定自己的 `AgentCard` 与 `AgentStreamHandler`，运行时彼此隔离，按卡片名路由。

## 2. 模块边界与依赖关系

```
                     a2a-sdk-core
          AgentStreamHandler / AgentChunk / AgentException
                          ▲
                          │
                   a2a-sdk-server
       ┌──────────────────┼──────────────────┐
       │                  │                  │
    a2a（协议层）      config（装配）      TransportMetadata
  Controller/Executor  Properties/Provider   ServiceLoader 声明
  Registry/JsonRpcSupport
                          │
                          ▼
               官方 A2A 1.0 服务端 SDK
        JSONRPCHandler / DefaultRequestHandler / 内存任务存储与事件总线
```

- 依赖方向为 `core ← server`，与 `a2a-sdk-nacos` 互不依赖。
- 业务模块实现 `a2a-sdk-core` 的 `AgentStreamHandler`，并以 `A2aAgent` Bean 把卡片与处理器绑定；本模块负责其余全部协议装配。
- 协议模型、任务存储、事件总线、SSE 格式化均复用官方 SDK，不自行实现 A2A 协议状态机。

## 3. 包结构与职责

```
com.dzc.a2a.server
├── EnableA2aServer.java                启用服务端装配的注解
├── a2a/
│   ├── A2aAgent.java                   卡片 + 处理器的绑定记录
│   ├── A2aAgentRegistry.java           多 Agent 注册表与独立运行时构建
│   ├── A2aController.java              HTTP 路由：卡片发现、JSON-RPC 与 SSE
│   ├── A2aExecutor.java                业务处理器 → A2A 任务事件
│   ├── A2aJsonRpcSupport.java          JSON-RPC 报文解析、校验与序列化
│   └── JsonRpcTransportMetadata.java   声明 JSONRPC 传输可用
└── config/
    ├── A2aServerConfiguration.java      Spring Bean 装配
    ├── A2aServerProperties.java         a2a.* 配置模型
    └── A2aConfigProvider.java           读取 SDK 默认配置并覆盖授权开关
```

### 3.1 启用与装配

**@EnableA2aServer**：通过 `@Import(A2aServerConfiguration.class)` 引入全部服务端 Bean。业务模块需要声明一个或多个 `A2aAgent` Bean；没有声明时启动直接失败。

**A2aServerConfiguration** 装配的 Bean：

| Bean | 职责 |
| --- | --- |
| `A2AConfigProvider` | 用 `A2aServerProperties.authorizationRequired()` 覆盖 SDK 默认配置 |
| `ExecutorService` | 虚拟线程执行器，供所有 Agent 的执行与事件消费共用；`destroyMethod="close"` 随容器关闭 |
| `A2aAgentRegistry` | 收集 `ObjectProvider<A2aAgent>` 的全部 Bean，为空时抛 `IllegalStateException`，否则调用 `A2aAgentRegistry.multi(...)` |
| `A2aController` | 注入注册表，暴露 HTTP 端点 |

### 3.2 A2aAgent —— 卡片与处理器的绑定

```java
public record A2aAgent(AgentCard card, AgentStreamHandler handler)
```

- 构造时对 `card` 与 `handler` 做非空校验。
- 多卡片模式下业务模块为每个 Agent 声明一个 `A2aAgent` Bean；`card.name()` 同时作为路由路径段与 Nacos 登记名，因此要求全局唯一且 URL 安全。

### 3.3 A2aAgentRegistry —— 多 Agent 运行时注册表

- `multi(definitions, properties, executorService)` 静态工厂：
  - 定义列表为空 → 抛 `IllegalArgumentException`；
  - 卡片名必须匹配 `[A-Za-z0-9][A-Za-z0-9._-]*`，否则抛 `IllegalArgumentException`；
  - 卡片名重复 → 抛 `IllegalArgumentException`；
  - 为每个 `A2aAgent` 构建一份独立 `AgentRuntime(card, JSONRPCHandler)`。
- 每个 Agent 独立持有的运行时设施：
  - `A2aExecutor`（绑定该 Agent 的 `AgentStreamHandler`）；
  - `InMemoryTaskStore`（任务状态）；
  - `MainEventBus` + `InMemoryQueueManager` + `MainEventBusProcessor`（事件分发与队列）；
  - `DefaultRequestHandler`（授权开关、完成超时取自 `A2aServerProperties`）；
  - `JSONRPCHandler`（官方 SDK 的 JSON-RPC 方法分发与流式 Publisher）。
- 所有 Agent 共享同一个虚拟线程 `ExecutorService`；任务存储与事件总线按 Agent 隔离，互不串扰。
- `resolve(agentId)`：`agentId` 为空或不存在时返回 `Optional.empty()`，由 Controller 转为 404。
- 注册表本身构造完成后不可变（`Map.copyOf`），运行期无写入。

### 3.4 A2aController —— HTTP 协议边界

| 端点 | 方法 | 行为 |
| --- | --- | --- |
| `/agents/{agentId}/.well-known/agent-card.json` | GET | 返回该 Agent 的 `AgentCard` JSON；未知 `agentId` 返回 404 |
| `/agents/{agentId}/a2a` | POST | 原生 JSON-RPC：按 `method` 分发 `SendMessage`（同步 JSON）或 `SendStreamingMessage`（SSE） |

请求处理流程：

1. 按路径中的 `agentId` 从注册表解析 `AgentRuntime`，未知 Agent 抛 `ResponseStatusException(404)`；
2. 解析 JSON 报文信封并先提取 `id`，保证后续校验失败时错误响应仍能回显合法 `id`；
3. 校验 JSON-RPC 版本与 `method`，仅接受 `SendMessage` 与 `SendStreamingMessage`；
4. 阻塞路径：调用 `JSONRPCHandler.onMessageSend`，把响应序列化为 UTF-8 JSON 直接写入 `HttpServletResponse`；
5. 流式路径：调用 `JSONRPCHandler.onMessageSendStream` 得到 `Flow.Publisher`，通过 `ResponseBodyEmitter` 逐帧写成 SSE；
6. 异常处理：
   - SDK 抛出的类型化 `A2AError` 按协议错误返回（流式请求按 SSE 发一条错误事件，阻塞请求返回 JSON-RPC 错误对象）；
   - 其他 `RuntimeException` 记录错误日志，对外返回 `InternalError("服务内部错误")`，不泄漏内部细节。

SSE 细节：

- 响应头：`Content-Type: text/event-stream;charset=UTF-8`、`Cache-Control: no-cache`；
- 每个事件通过官方 `SseFormatter.formatResponseAsSSE(item, eventId)` 格式化，事件 id 从 0 递增；
- 订阅时一次性 `request(Long.MAX_VALUE)`，不设背压；
- `ResponseBodyEmitter` 的 `onTimeout` / `onError` / `onCompletion` 统一触发 `cancel`：取消 `Flow.Subscription` 并调用 `callContext.invokeEventConsumerCancelCallback()`，防止客户端断开后后台继续消费事件；
- 事件源异常（`onError`）时补发一条 `InternalError` SSE 事件后 `complete()`。

### 3.5 A2aJsonRpcSupport —— 报文辅助

包内私有工具类，集中处理 JSON-RPC 边界细节：

| 方法 | 职责 |
| --- | --- |
| `parseEnvelope` | 空报文 / 解析失败 → `JSONParseError(-32700)`；顶层非对象（含批量数组）→ `InvalidRequestError(-32600)` |
| `extractId` | 先于其他字段提取 `id`；非字符串/数字/null 抛 `InvalidRequestError` |
| `envelopeMethod` | 校验 `jsonrpc == "2.0"`、`method` 存在且受支持，否则 `InvalidRequestError` 或 `MethodNotFoundError(-32601)` |
| `toSendMessage` / `toSendStreamingMessage` | 复用已解析 JSON 树转换为 SDK 请求对象；类型不匹配或 `params.message` 缺失 → `InvalidParamsError(-32602)` |
| `errorToJson` | 手工构造错误信封，显式写出 `id`（包括 `null`）且不带 `result`；规避 SDK 默认 Gson 省略 null `id` 的问题 |
| `toJson` | 统一把 SDK 的 checked `JsonProcessingException` 包成 `IllegalStateException` |
| `callContext` | 构造 `ServerCallContext`：匿名用户 `UnauthenticatedUser.INSTANCE`、空所需作用域、请求协议版本取自 `A2A-Version` 请求头，并把 `a2a.streaming` 标记放入 `state` |

`STREAMING_STATE_KEY = "a2a.streaming"` 是 Controller 与 `A2aExecutor` 之间的约定：Controller 调用阻塞或流式处理器时写入标记，执行器据此选择调用 `answer` 还是 `stream`。

### 3.6 A2aExecutor —— 业务处理器适配器

`A2aExecutor` 实现官方 SDK 的 `AgentExecutor`，把一次 A2A 执行请求转换为对 `AgentStreamHandler` 的调用：

- `execute`：
  - 从 `RequestContext` 取出 `taskId` 与用户输入（多段文本以换行拼接）；
  - 用户输入为空白 → `emitter.fail(new A2AError(-32602, "查询内容为空"))`；
  - `emitter.startWork()` 后按流式标记进入 `streamAnswer` 或 `blockingAnswer`。
- `cancel`：记录日志并调用 `emitter.cancel()`。
- `blockingAnswer`：
  - 调用 `streamHandler.answer(query)`；
  - 产出单个 `TextPart` artifact，`lastChunk=true`，metadata 带 `channel=answer`；
  - 空回答视为失败。
- `streamAnswer`：
  - 调用 `streamHandler.stream(query, consumer)`；
  - 按 `AgentChunk.channel` 为每个通道维护独立 `ArtifactState`（固定 `artifactId` 与分块计数）；
  - 同通道首块 `append=false`，后续 `append=true`，`chunk.last()` 直接作为 artifact 的最后一块标记；
  - metadata 带 `channel`；统计 `answer` 通道分块数，为 0 时视为失败。
- 业务错误映射：

| 情况 | A2A 错误 |
| --- | --- |
| 抛出 `AgentException` | `A2AError(-32000, 异常消息)`，记 warn |
| 抛出其他 `RuntimeException` | `A2AError(-32000, "Agent 处理失败，请稍后重试")`，记 error |
| 返回空白回答 / 无 `answer` 分块 | `A2AError(-32000, "Agent 未返回内容，请稍后重试")` |
| 输入为空 | `A2AError(-32602, "查询内容为空")` |

### 3.7 传输声明与配置提供方

- `JsonRpcTransportMetadata`：实现官方 `TransportMetadata`，声明 JSONRPC 传输可用；通过 `META-INF/services/org.a2aproject.sdk.server.TransportMetadata` 被 `AgentCardValidator` 以 ServiceLoader 发现，否则卡片校验会拒绝 JSONRPC 绑定。
- `A2aConfigProvider`：实现官方 `A2AConfigProvider`，用本类 ClassLoader 读取 `META-INF/a2a-defaults.properties`（多份资源先到先得），并覆盖 `a2a.authorization.required` 为配置值。SDK 默认 fail-closed，本机匿名演示默认 fail-open（`false`）。

### 3.8 A2aServerProperties —— 配置模型

绑定前缀 `a2a`：

| 配置键 | 默认值 | 说明 |
| --- | --- | --- |
| `a2a.authorization-required` | `false` | 是否要求授权；本机匿名演示默认关闭 |
| `a2a.agent-completion-timeout-seconds` | `120` | 等待 Agent 任务完成的秒数；非正数回退默认值 |
| `a2a.consumption-completion-timeout-seconds` | `120` | 等待流式事件消费完成的秒数；非正数回退默认值 |

卡片内容与对外地址不在这里配置，由业务模块提供的 `A2aAgent` / `AgentCard` Bean 决定。

## 4. 运行时数据流

### 4.1 启动装配

```
Spring 容器刷新
  └─ @EnableA2aServer → A2aServerConfiguration
       ├─ A2AConfigProvider（覆盖授权开关）
       ├─ ExecutorService（虚拟线程池）
       ├─ A2aAgentRegistry
       │     └─ 收集全部 A2aAgent Bean
       │          └─ 每个 Agent：A2aExecutor + 内存任务存储/事件总线/队列 + DefaultRequestHandler + JSONRPCHandler
       └─ A2aController(registry)
```

### 4.2 阻塞请求（SendMessage）

```
POST /agents/{agentId}/a2a
  └─ A2aController：解析信封 → 提取 id → 校验 method → 转换 SendMessageRequest
       └─ runtime.handler().onMessageSend
            └─ DefaultRequestHandler → A2aExecutor.execute（streaming=false）
                 └─ AgentStreamHandler.answer(userInput)
                      └─ addArtifact(TextPart, channel=answer, last=true) → complete()
       └─ 响应 JSON 写回 HttpServletResponse
```

### 4.3 流式请求（SendStreamingMessage）

```
POST /agents/{agentId}/a2a
  └─ A2aController：解析信封 → 校验 method → 转换 SendStreamingMessageRequest
       └─ runtime.handler().onMessageSendStream → Flow.Publisher
            └─ ResponseBodyEmitter + Flow.Subscriber
                 └─ DefaultRequestHandler（事件总线 / 任务存储）
                      └─ A2aExecutor.execute（streaming=true）
                           └─ AgentStreamHandler.stream(userInput, consumer)
                                └─ 每块 AgentChunk → addArtifact（同通道累积）
                 └─ 每个事件经 SseFormatter 格式化为 SSE 帧发送
                 └─ onComplete → emitter.complete()
```

## 5. 设计取舍与演进边界

### 已做的取舍

1. **一应用多卡片，不做单卡片兼容**：路由统一为 `/agents/{agentId}/...`，每个 Agent 拥有独立执行器、任务存储与事件总线；不同 Agent 的请求状态不会互相污染。
2. **卡片名即路由段**：要求匹配 `[A-Za-z0-9][A-Za-z0-9._-]*` 且唯一，避免路径歧义；卡片 `supportedInterfaces` 中公布的地址由业务模块按同一路由约定填写，Nacos 注册端点也从该地址推导，保证卡片、路由与登记信息同源。
3. **复用官方 SDK 运行时**：任务存储、事件总线、JSON-RPC 处理器与 SSE 格式化都使用官方实现，本模块只补 Spring MVC 适配与业务契约桥接，避免自研协议状态机。
4. **Controller 直接写 `HttpServletResponse`**：阻塞响应与 SSE 错误路径都能精确控制响应头与 UTF-8 编码，不依赖 Spring 内容协商；流式正常路径用 `ResponseBodyEmitter` 支持异步分帧与客户端断开回调。
5. **错误信封手工构造**：官方 `A2AErrorResponse` 默认序列化会省略 `id=null`，不符合 JSON-RPC 2.0 要求，因此在边界显式补齐 `id`。
6. **流式模式通过 `ServerCallContext.state` 传递**：Controller 与执行器不需要各自保存状态，也无需为阻塞/流式各建一套执行器。
7. **无认证首版**：统一使用匿名用户，不解析任何凭证；需要认证时再在 Controller 边界扩展。
8. **内存任务存储**：当前是单轮查询场景，无需持久化；服务重启后任务状态不保留。
9. **共享虚拟线程池**：所有 Agent 共用同一 `ExecutorService`，避免每个 Agent 重复建池；线程数随虚拟线程模型按需增长，容器关闭统一释放。
10. **推送通知显式传 `PushNotificationSender.NOOP`**：卡片声明不支持推送，但 SDK 事件处理器对每个流式事件都会调用发送器，传 null 会在异步线程空指针。

### 什么该放进本模块，什么不该

| 放进本模块 | 不放进本模块 |
| --- | --- |
| A2A 1.0 JSON-RPC/SSE 端点、路由与报文校验 | 业务 Agent 的提示词、模型调用与工具逻辑 |
| 多 Agent 注册表与每个 Agent 的独立运行时装配 | 卡片的具体内容与接口地址（由业务模块 `AgentCard` 提供） |
| `AgentStreamHandler` 到 A2A 任务/事件的适配 | Nacos 注册与发现（属于 `a2a-sdk-nacos`） |
| 授权开关、超时等执行器行为配置 | 调用远端智能体的客户端与编排逻辑 |

## 6. 文件清单

| 文件 | 职责 |
| --- | --- |
| `EnableA2aServer.java` | 启用服务端装配注解，导入 `A2aServerConfiguration` |
| `a2a/A2aAgent.java` | 卡片与处理器的绑定记录，构造非空校验 |
| `a2a/A2aAgentRegistry.java` | 多 Agent 注册表：名称校验、唯一性校验、独立运行时构建与按名解析 |
| `a2a/A2aController.java` | `/agents/{agentId}/.well-known/agent-card.json` 与 `/agents/{agentId}/a2a` 端点、SSE 分帧与取消 |
| `a2a/A2aExecutor.java` | 调用 `AgentStreamHandler`，阻塞/流式产出 artifact 与错误映射 |
| `a2a/A2aJsonRpcSupport.java` | JSON-RPC 信封解析、校验、请求转换、错误响应与调用上下文 |
| `a2a/JsonRpcTransportMetadata.java` | 声明 JSONRPC 传输可用 |
| `config/A2aServerConfiguration.java` | Spring Bean 装配：配置提供方、线程池、注册表、控制器 |
| `config/A2aServerProperties.java` | `a2a.*` 配置模型与默认值归一化 |
| `config/A2aConfigProvider.java` | 读取 SDK 默认配置并覆盖授权开关 |
| `resources/META-INF/services/org.a2aproject.sdk.server.TransportMetadata` | ServiceLoader 注册 `JsonRpcTransportMetadata` |
| `src/test/java/.../A2aAgentRegistryTest.java` | 注册表多卡片解析、重名与非法名称校验单测 |
| `src/test/java/.../A2aControllerTest.java` | 按 `agentId` 路由卡片与消息、未知 Agent 返回 404 的控制器单测 |
