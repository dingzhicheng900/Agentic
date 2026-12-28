# AgentScope Java v2.0.5 — AG-UI 官方示例与接入说明

> 调研对象：<https://github.com/agentscope-ai/agentscope-java/tree/v2.0.5>（tag `v2.0.5`，commit `5df96ea7262e9d2e50953cdb1ac01061ff6e6002`）
> 本文只描述该 tag 中实际存在的官方文档、示例与扩展代码。

## 1. 官方资料分布

| 资料 | 位置 | 说明 |
| --- | --- | --- |
| v2 协议文档 | [`docs/v2/zh/integration/protocol/agui.md`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/protocol/agui.md)（英文版 [`docs/v2/en/integration/protocol/agui.md`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/en/integration/protocol/agui.md)） | 依赖、快速上手、事件映射、子 Agent、Converter/Enricher、Token Usage、RuntimeContext、Spring Boot 集成、HITL、示例项目 |
| v1 协议文档 | [`docs/v1/zh/docs/task/agui.md`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v1/zh/docs/task/agui.md) | 旧版接入方式，含 `@AguiAgentId` 注解注册、`@ag-ui/client` 与 CopilotKit 前端示例 |
| 协议扩展 | [`agentscope-extensions/agentscope-extensions-protocol/agentscope-extensions-agui`](https://github.com/agentscope-ai/agentscope-java/tree/v2.0.5/agentscope-extensions/agentscope-extensions-protocol/agentscope-extensions-agui) | `AgentEvent` → AG-UI 事件适配器、模型、编码器 |
| Spring Boot Starter | [`agentscope-extensions/agentscope-spring-boot-starters/agentscope-agui-spring-boot-starter`](https://github.com/agentscope-ai/agentscope-java/tree/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-agui-spring-boot-starter) | 自动装配 MVC / WebFlux 入口、Agent 注册表、会话管理 |
| 独立示例 | [`agentscope-examples/agui`](https://github.com/agentscope-ai/agentscope-java/tree/v2.0.5/agentscope-examples/agui) | Spring WebFlux + 原生 HTML/JS 前端，演示多 Agent 路由、自定义 Converter/Enricher、Token Usage、HITL |
| 全栈高级示例 | [`agentscope-examples/agentscope-copilotkit`](https://github.com/agentscope-ai/agentscope-java/tree/v2.0.5/agentscope-examples/agentscope-copilotkit) | AgentScope + AG-UI + CopilotKit v2，含多路由 Runtime、线程、共享状态、A2UI、前端工具、HITL |

## 2. 依赖接入

独立示例 `agentscope-examples/agui/pom.xml` 的依赖组合：

- [`agentscope-examples/agui/pom.xml#L53-L70`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agui/pom.xml#L53-L70)
  - `io.agentscope:agentscope-core`
  - `io.agentscope:agentscope-extensions-model-dashscope`
  - `io.agentscope:agentscope-extensions-agui`
  - `io.agentscope:agentscope-agui-spring-boot-starter`
  - `org.springframework.boot:spring-boot-starter-webflux`

官方文档的依赖说明见 [`docs/v2/zh/integration/protocol/agui.md#L28-L48`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/protocol/agui.md#L28-L48)：手动使用适配器只加 `agentscope-extensions-agui`，Spring Boot 应用加 `agentscope-agui-spring-boot-starter`。

## 3. 后端接入（独立示例 `agentscope-examples/agui`）

### 3.1 启动类

- 位置：[`AguiExampleApplication.java#L32-L52`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agui/src/main/java/io/agentscope/examples/agui/AguiExampleApplication.java#L32-L52)
- 普通 `@SpringBootApplication`，默认端口 `8080`，调用入口为 `POST /agui/run`。
- 启动后打印 curl 示例，前端静态页由 Spring Boot 直接托管。

### 3.2 注册多个 Agent：`AguiAgentRegistryCustomizer`

- 位置：[`AgentConfiguration.java#L58-L81`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agui/src/main/java/io/agentscope/examples/agui/config/AgentConfiguration.java#L58-L81)
- 通过 `registry.registerFactory(id, supplier)` 注册了三个 Agent：
  - `default`：带工具（天气、计算）的 ReActAgent
  - `chat`：无工具纯聊天
  - `calculator`：只做计算的 ReActAgent
- 注释说明客户端可用三种方式选 Agent：
  1. URL 路径：`POST /agui/run/{agentId}`
  2. HTTP Header：`X-Agent-Id: agentId`
  3. 请求体：`forwardedProps.agentId`

官方文档补充了另一种注册方式：把 `Agent` 作为 Spring Bean 暴露，starter 会自动扫描注册；Bean 名默认作为 agentId，可用 `@AguiAgentId` 覆盖，prototype Bean 会按请求创建新实例。见 [`AguiAgentAutoRegistration.java#L37-L80`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-agui-spring-boot-starter/src/main/java/io/agentscope/spring/boot/agui/common/AguiAgentAutoRegistration.java#L37-L80) 与 [`docs/v1/zh/docs/task/agui.md#L53-L73`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v1/zh/docs/task/agui.md#L53-L73)。

### 3.3 自定义事件转换与增强

示例注册了两个扩展 Bean：

- `AgentEventConverter`：[`AgentConfiguration.java#L83-L106`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agui/src/main/java/io/agentscope/examples/agui/config/AgentConfiguration.java#L83-L106)
  - 拦截 `CustomEvent`，把它转换成 AG-UI `CUSTOM` 事件，name 为 `example_custom_event`，并附上 `originalName` / `originalValue` / `convertedBy`。
- `AguiEventEnricher`：[`AgentConfiguration.java#L108-L116`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agui/src/main/java/io/agentscope/examples/agui/config/AgentConfiguration.java#L108-L116)
  - 给所有事件补 `timestamp`，并在需要时补 `rawEvent`（具体实现 `enrichExampleEvent` 在下方）。

官方文档说明：starter 会自动收集 `AgentEventConverter` 和 `AguiEventEnricher` Bean，并按 `@Order` / `Ordered` 排序，见 [`docs/v2/zh/integration/protocol/agui.md#L130-L170`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/protocol/agui.md#L130-L170)。

### 3.4 配置

- 位置：[`agentscope-examples/agui/src/main/resources/application.yml#L31-L54`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agui/src/main/resources/application.yml#L31-L54)
- 关键配置：
  - `agentscope.agui.path-prefix: /agui`
  - `cors-enabled: true`
  - `run-timeout: 10m`
  - `emit-state-events: true`
  - `emit-tool-call-args: true`
  - `emit-token-usage: true`
  - `default-agent-id: default`
  - `agent-id-header: X-Agent-Id`
  - `enable-path-routing: true`
  - `server-side-memory: true`
  - `max-thread-sessions: 1000`
  - `session-timeout-minutes: 30`
  - `enable-reasoning: true`

完整属性定义见 [`AguiProperties.java#L39-L140`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-agui-spring-boot-starter/src/main/java/io/agentscope/spring/boot/agui/common/AguiProperties.java#L39-L140)。

### 3.5 Starter 自动暴露的端点

- WebFlux 自动配置注册：
  - `POST /agui/run`
  - `POST /agui/run/{agentId}`（`enable-path-routing` 开启时）
  - 见 [`AgentscopeAguiWebFluxAutoConfiguration.java#L136-L161`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-agui-spring-boot-starter/src/main/java/io/agentscope/spring/boot/agui/webflux/AgentscopeAguiWebFluxAutoConfiguration.java#L136-L161)
- MVC 控制器同样通过 `SseEmitter` 输出 SSE，见 [`AguiMvcController.java#L49-L53`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-agui-spring-boot-starter/src/main/java/io/agentscope/spring/boot/agui/mvc/AguiMvcController.java#L49-L53)。
- 自动装配清单见 [`META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-agui-spring-boot-starter/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports)。

## 4. 前端接入（独立示例的原生 HTML/JS）

### 4.1 页面与请求

- 页面入口：[`agentscope-examples/agui/src/main/resources/static/index.html`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agui/src/main/resources/static/index.html)
- 创建客户端：`const client = new AguiClient('/agui/run')`，见 [`index.html#L360-L371`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agui/src/main/resources/static/index.html#L360-L371)
- 声明前端工具 `request_approval`：见 [`index.html#L377-L394`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agui/src/main/resources/static/index.html#L377-L394)
- 每次运行构造 `RunAgentInput`：
  ```js
  const runInput = {
      threadId: threadId,
      runId: 'run-' + Date.now(),
      messages: messagesForServer,
      tools: frontendTools
  };
  await client.run(runInput, { /* 事件回调 */ });
  ```
  见 [`index.html#L577-L584`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agui/src/main/resources/static/index.html#L577-L584)。

### 4.2 最小 SSE 客户端实现

- 位置：[`agentscope-examples/agui/src/main/resources/static/js/agui-client.js`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agui/src/main/resources/static/js/agui-client.js)
- `AguiClient.run()` 用 `fetch` POST JSON，`Accept: text/event-stream`，见 [`agui-client.js#L81-L92`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agui/src/main/resources/static/js/agui-client.js#L81-L92)。
- 自己按 `\n\n` / `\r\n\r\n` 切分 SSE，解析 `data:` 行后调用 `handleEvent`，见 [`agui-client.js#L100-L180`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agui/src/main/resources/static/js/agui-client.js#L100-L180)。
- 事件分发覆盖：
  - `RUN_STARTED` / `RUN_FINISHED`
  - `TEXT_MESSAGE_START` / `TEXT_MESSAGE_CONTENT` / `TEXT_MESSAGE_END`
  - `REASONING_MESSAGE_*`
  - `TOOL_CALL_START` / `TOOL_CALL_ARGS` / `TOOL_CALL_END` / `TOOL_CALL_RESULT`
  - `STATE_SNAPSHOT` / `STATE_DELTA`
  - `RAW` / `CUSTOM`
  - 见 [`agui-client.js#L194-L280`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agui/src/main/resources/static/js/agui-client.js#L194-L280)。

### 4.3 HITL 审批演示

- 页面里的审批流程：用户点击批准/拒绝后，示例把结果包装成 `role: "tool"` 的消息并携带匹配的 `toolCallId`，然后重新发起一次 run，见 [`index.html#L508-L552`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agui/src/main/resources/static/index.html#L508-L552)。
- 这是前端工具结果回传的写法。对于服务端挂起的工具/权限确认，官方文档推荐使用 AG-UI 官方 `resume[]` 字段恢复，见 [`docs/v2/zh/integration/protocol/agui.md#L270-L346`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/protocol/agui.md#L270-L346)。

## 5. 全栈示例 `agentscope-examples/agentscope-copilotkit`

该示例在 AG-UI 之上接入 CopilotKit v2，是 v2.0.5 里功能最完整的 AG-UI 官方示例。

- 后端依赖：[`agentscope-copilotkit/pom.xml#L53-L66`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/pom.xml#L53-L66)
- 前端依赖：`@ag-ui/client ^0.0.57`、`@copilotkit/react-core ^1.69.2`、`@copilotkit/a2ui-renderer ^1.69.2`，见 [`frontend/package.json#L10-L23`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/frontend/package.json#L10-L23)
- 多路由 Runtime 路由定义：[`CopilotKitRouteConfiguration.java#L51-L125`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/src/main/java/io/agentscope/examples/copilotkit/config/CopilotKitRouteConfiguration.java#L51-L125)
  - `GET /agui/run/info`
  - `GET/POST/PATCH/DELETE /agui/run/threads...`
  - `POST /agui/run/agent/{agentId}/connect`（SSE 事件回放）
  - `POST /agui/run/agent/{agentId}/run`
  - `POST /agui/run/agent/{agentId}/stop/{threadId}`
- 前端 Provider 配置：`<CopilotKit runtimeUrl="/agui/run" useSingleEndpoint={false} agent="workbench">`，见 [`frontend/src/main.tsx#L13-L26`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/frontend/src/main.tsx#L13-L26)
- 能力矩阵与运行方式见 [`agentscope-copilotkit/README.md#L3-L45`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-examples/agentscope-copilotkit/README.md#L3-L45)。

## 6. 事件映射与扩展点速查

官方事件映射表见 [`docs/v2/zh/integration/protocol/agui.md#L73-L89`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/protocol/agui.md#L73-L89)：

| AgentScope 事件/内容 | AG-UI 事件 |
| --- | --- |
| `AgentStartEvent` | `RUN_STARTED` |
| `AgentEndEvent` | `RUN_FINISHED` |
| 文本 | `TEXT_MESSAGE_START/CONTENT/END` |
| 推理（`enableReasoning=true`） | `REASONING_MESSAGE_START/CONTENT/END` |
| 工具调用与参数增量 | `TOOL_CALL_START/ARGS/END` |
| 工具结果 | `TOOL_CALL_RESULT` |
| `CustomEvent` | `CUSTOM` |
| token usage（`emitTokenUsage=true`） | `CUSTOM`（`name=token_usage`） |
| 未映射 `AgentEvent` | `RAW` |

Spring Boot 可扩展 Bean（文档 [`#L237-L254`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/protocol/agui.md#L237-L254)）：

- `AgentEventConverter`
- `AguiEventEnricher`
- `AguiRuntimeContextResolver`
- `AguiAgentAdapterFactory`

## 7. 运行方式

来自官方文档 [`docs/v2/zh/integration/protocol/agui.md#L348-L358`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/protocol/agui.md#L348-L358)：

```bash
export DASHSCOPE_API_KEY=your-key
cd agentscope-examples/agui
mvn spring-boot:run
```

启动后访问 `http://localhost:8080`。

## 8. 注意事项

1. 示例默认使用 DashScope 模型，需要 `DASHSCOPE_API_KEY`。
2. `RUN_ERROR` 与 `RUN_FINISHED` 互斥；只有旧客户端才开启 `emit-run-finished-after-error=true`，见文档 [`#L89`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/protocol/agui.md#L89)。
3. 默认 `server-side-memory=false`，示例显式开启为 `true` 才按 `threadId` 保留会话。
4. 示例 `index.html` 的 HITL 演示采用“前端工具结果作为 tool 消息回传”的方式；服务端中断恢复应以文档中的 `resume[]` 协议为准。
5. `forwardedProps` 来自客户端请求体，不能当作可信身份来源；身份应由认证链路或 `AguiRuntimeContextResolver` 注入，见文档 [`#L256`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/protocol/agui.md#L256)。
