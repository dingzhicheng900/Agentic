# AgentScope Java v2.0.5 — A2A 官方示例与接入说明

> 调研对象：<https://github.com/agentscope-ai/agentscope-java/tree/v2.0.5>（tag `v2.0.5`，commit `5df96ea7262e9d2e50953cdb1ac01061ff6e6002`）
> 本文只描述该 tag 中实际存在的官方文档、示例与代码。

## 0. 重要结论

在 `v2.0.5` 中：

1. **`agentscope-examples` 下没有单独的 A2A 示例模块**（没有 `agentscope-examples/a2a`）。
2. A2A 的官方接入资料主要是：
   - 协议文档：`docs/v2/zh/integration/protocol/a2a.md`（英文版同路径 `en`），以及旧版 `docs/v1/zh/docs/task/a2a.md`；
   - 客户端扩展：`agentscope-extensions-a2a-client`（`A2aAgent` 包装远端 Agent）；
   - 服务端扩展：`agentscope-extensions-a2a-server`（`AgentScopeA2aServer` 暴露本地 ReActAgent）；
   - Spring Boot Starter：`agentscope-a2a-spring-boot-starter`（自动装配 Server 与 MVC 控制器）；
   - Nacos 注册发现：`agentscope-extensions-nacos-a2a` 与 `agentscope-nacos-spring-boot-starter`。
3. **v2 文档中的部分代码片段与 v2.0.5 实际 API 不一致**，详见第 5 节。

## 1. 官方资料分布

| 资料 | 位置 | 说明 |
| --- | --- | --- |
| v2 A2A 文档 | [`docs/v2/zh/integration/protocol/a2a.md`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/protocol/a2a.md)（英文 [`docs/v2/en/integration/protocol/a2a.md`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/en/integration/protocol/a2a.md)） | 客户端/服务端依赖与用法、Spring Boot Starter 指引 |
| v1 A2A 文档 | [`docs/v1/zh/docs/task/a2a.md`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v1/zh/docs/task/a2a.md) | 更完整的示例：Spring Boot 配置、手动创建 Server、AgentCard、Nacos 自动注册、任务中断 |
| Nacos 文档 | [`docs/v2/zh/integration/infrastructure/nacos.md#L14-L53`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/infrastructure/nacos.md#L14-L53) | A2A 注册发现用法 |
| 客户端扩展 | [`agentscope-extensions/agentscope-extensions-protocol/agentscope-extensions-a2a/agentscope-extensions-a2a-client`](https://github.com/agentscope-ai/agentscope-java/tree/v2.0.5/agentscope-extensions/agentscope-extensions-protocol/agentscope-extensions-a2a/agentscope-extensions-a2a-client) | `A2aAgent`、`AgentCardResolver`、消息/事件转换 |
| 服务端扩展 | [`agentscope-extensions/agentscope-extensions-protocol/agentscope-extensions-a2a/agentscope-extensions-a2a-server`](https://github.com/agentscope-ai/agentscope-java/tree/v2.0.5/agentscope-extensions/agentscope-extensions-protocol/agentscope-extensions-a2a/agentscope-extensions-a2a-server) | `AgentScopeA2aServer`、JSON-RPC transport、AgentRunner、注册中心接口 |
| Spring Boot Starter | [`agentscope-extensions/agentscope-spring-boot-starters/agentscope-a2a-spring-boot-starter`](https://github.com/agentscope-ai/agentscope-java/tree/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-a2a-spring-boot-starter) | 自动装配 server、AgentCard 控制器、JSON-RPC 控制器、启动后注册监听 |
| Nacos 扩展 | [`agentscope-extensions/agentscope-extensions-nacos/agentscope-extensions-nacos-a2a`](https://github.com/agentscope-ai/agentscope-java/tree/v2.0.5/agentscope-extensions/agentscope-extensions-nacos/agentscope-extensions-nacos-a2a) | `NacosAgentRegistry`、`NacosAgentCardResolver` |
| Nacos Starter | [`agentscope-extensions/agentscope-spring-boot-starters/agentscope-nacos-spring-boot-starter`](https://github.com/agentscope-ai/agentscope-java/tree/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-nacos-spring-boot-starter) | 自动创建 Nacos A2A 客户端、注册器与解析器 Bean |

## 2. 架构概览

- **客户端**：`agentscope-extensions-a2a-client` 把远端 A2A Agent 包装成本地 `Agent`，可以直接 `agent.call(...)`，也能组合进 Pipeline、MsgHub、Subagent，见 [`docs/v2/zh/integration/protocol/a2a.md#L6-L11`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/protocol/a2a.md#L6-L11) 与 [`#L62`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/protocol/a2a.md#L62)。
- **服务端**：`AgentScopeA2aServer` 本身不监听端口、不暴露 endpoint，只负责构建组件和组装请求处理链；监听端口由 Spring Boot / Quarkus / Vert.x 等 Web 框架完成，见 [`AgentScopeA2aServer.java#L55-L80`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-extensions-protocol/agentscope-extensions-a2a/agentscope-extensions-a2a-server/src/main/java/io/agentscope/core/a2a/server/AgentScopeA2aServer.java#L55-L80) 与文档 [`#L106`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/protocol/a2a.md#L106)。

## 3. 客户端：调用远端 A2A Agent

### 3.1 依赖

官方文档 [`docs/v2/zh/integration/protocol/a2a.md#L15-L23`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/protocol/a2a.md#L15-L23)：

```xml
<dependency>
    <groupId>io.agentscope</groupId>
    <artifactId>agentscope-extensions-a2a-client</artifactId>
    <version>${agentscope.version}</version>
</dependency>
```

### 3.2 方式一：直接传入 AgentCard

文档 [`#L25-L43`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/protocol/a2a.md#L25-L43)：

```java
AgentCard card = AgentCard.builder()
    .name("remote-translator")
    .url("http://other-service:8080")
    // ...
    .build();

A2aAgent remote = A2aAgent.builder()
    .name("remote-translator")
    .agentCard(card)
    .build();

Msg result = remote.call(new UserMessage("Translate to English: 你好")).block();
```

`A2aAgent.builder().agentCard(...)` 内部会转成 `FixedAgentCardResolver`，见 [`A2aAgent.java#L431-L432`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-extensions-protocol/agentscope-extensions-a2a/agentscope-extensions-a2a-client/src/main/java/io/agentscope/core/a2a/agent/A2aAgent.java#L431-L432)。

### 3.3 方式二：通过 well-known 自动获取 AgentCard

`WellKnownAgentCardResolver` 位于 [`WellKnownAgentCardResolver.java#L37-L121`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-extensions-protocol/agentscope-extensions-a2a/agentscope-extensions-a2a-client/src/main/java/io/agentscope/core/a2a/agent/card/WellKnownAgentCardResolver.java#L37-L121)。

> v2.0.5 中该类的构造函数是 `private`，必须通过 `builder()` 创建；文档中的 `new WellKnownAgentCardResolver(...)` 片段不可直接编译。

实际可用写法：

```java
WellKnownAgentCardResolver resolver = WellKnownAgentCardResolver.builder()
    .baseUrl("http://127.0.0.1:8080")
    .relativeCardPath("/.well-known/agent-card.json") // 默认值
    .authHeaders(Map.of())
    .build();

A2aAgent remote = A2aAgent.builder()
    .name("remote")
    .agentCardResolver(resolver)
    .build();
```

对应源码：[`WellKnownAgentCardResolver.java#L65-L121`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-extensions-protocol/agentscope-extensions-a2a/agentscope-extensions-a2a-client/src/main/java/io/agentscope/core/a2a/agent/card/WellKnownAgentCardResolver.java#L65-L121)。

### 3.4 方式三：从 Nacos 发现

- 文档：[`docs/v2/zh/integration/infrastructure/nacos.md#L43-L53`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/infrastructure/nacos.md#L43-L53)

```java
NacosAgentCardResolver resolver = new NacosAgentCardResolver(props, "translator-agent");
A2aAgent remote = A2aAgent.builder()
    .name("translator")
    .agentCardResolver(resolver)
    .build();
```

- 使用 Spring Boot 时，引入 `agentscope-nacos-spring-boot-starter` 并开启 `agentscope.a2a.nacos` 后，会自动提供 `NacosAgentCardResolver` Bean，见 [`AgentscopeA2aNacosAutoConfiguration.java#L104-L114`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-nacos-spring-boot-starter/src/main/java/io/agentscope/spring/boot/nacos/AgentscopeA2aNacosAutoConfiguration.java#L104-L114)。

### 3.5 客户端行为要点

来自文档 [`docs/v2/zh/integration/protocol/a2a.md#L62-L68`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/protocol/a2a.md#L62-L68)：

- `call()` 对已完成任务优先返回输出 artifacts；没有 artifacts 时返回最终状态消息。
- 非流式响应若任务仍为 `SUBMITTED` 或 `WORKING`，抛 `IllegalStateException`；`A2aAgent` 不轮询未完成任务。
- `INPUT_REQUIRED` / `AUTH_REQUIRED` 任务返回状态消息，并带 `_agentscope_a2a_task_id`、`_agentscope_a2a_task_state` 元数据，远端任务保持开放。
- 取消或超时会关闭默认 JSON-RPC SSE 流，并在已知任务 id 时尽力取消远端任务（后台线程，预算 2 秒）。

## 4. 服务端：把 ReActAgent 暴露成 A2A Server

### 4.1 依赖

- 核心服务端模块：`io.agentscope:agentscope-extensions-a2a-server`，见文档 [`#L72-L80`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/protocol/a2a.md#L72-L80)。
- Spring Boot Starter 实际 artifactId 是 **`agentscope-a2a-spring-boot-starter`**，见 [`agentscope-a2a-spring-boot-starter/pom.xml#L27-L29`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-a2a-spring-boot-starter/pom.xml#L27-L29)。

### 4.2 手动构建 `AgentScopeA2aServer`

v2.0.5 实际 API 是静态工厂 `builder(ReActAgent.Builder)` 或 `builder(AgentRunner)`，再加 `withTransport(...)`：

```java
ReActAgent.Builder agentBuilder = ReActAgent.builder()
    .name("backend-agent")
    .model(model);

AgentScopeA2aServer server = AgentScopeA2aServer.builder(agentBuilder)
    .withTransport(new JsonRpcTransportProperties())
    // .agentCard(customCard)
    // .withAgentRegistry(myRegistry)
    .build();

// 在 Web 框架的 controller 中委托请求
TransportWrapper wrapper = server.getTransportWrapper("JSONRPC");
// ... wrapper.handleRequest(...)

server.postEndpointReady(); // Web 服务监听端口后调用，触发注册等动作
```

对应源码：

- `builder(ReActAgent.Builder)` / `builder(AgentRunner)`：[`AgentScopeA2aServer.java#L174-L186`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-extensions-protocol/agentscope-extensions-a2a/agentscope-extensions-a2a-server/src/main/java/io/agentscope/core/a2a/server/AgentScopeA2aServer.java#L174-L186)
- `withTransport(...)`：[`#L235-L240`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-extensions-protocol/agentscope-extensions-a2a/agentscope-extensions-a2a-server/src/main/java/io/agentscope/core/a2a/server/AgentScopeA2aServer.java#L235-L240)
- `getTransportWrapper(...)`：[`#L113-L135`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-extensions-protocol/agentscope-extensions-a2a/agentscope-extensions-a2a-server/src/main/java/io/agentscope/core/a2a/server/AgentScopeA2aServer.java#L113-L135)
- `postEndpointReady()`：[`#L161-L163`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-extensions-protocol/agentscope-extensions-a2a/agentscope-extensions-a2a-server/src/main/java/io/agentscope/core/a2a/server/AgentScopeA2aServer.java#L161-L163)

可选组件（文档 [`#L108-L112`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/protocol/a2a.md#L108-L112)）：

- `TaskStore` / `QueueManager`：默认内存实现，可替换持久化实现
- `PushNotificationConfigStore` / `PushNotificationSender`
- `AgentRegistry`：把 AgentCard 注册到外部注册中心（如 Nacos）

### 4.3 Spring Boot Starter 自动装配

自动配置类：[`AgentscopeA2aAutoConfiguration.java`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-a2a-spring-boot-starter/src/main/java/io/agentscope/spring/boot/a2a/AgentscopeA2aAutoConfiguration.java)

- 生效条件：`agentscope.a2a.server.enabled` 未配置或为 `true`，且是 Web 应用，见 [`#L61-L68`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-a2a-spring-boot-starter/src/main/java/io/agentscope/spring/boot/a2a/AgentscopeA2aAutoConfiguration.java#L61-L68)
- AgentRunner 来源二选一：
  - 容器中存在 `ReActAgent` Bean → `ReActAgentWithStarterRunner`，见 [`#L70-L75`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-a2a-spring-boot-starter/src/main/java/io/agentscope/spring/boot/a2a/AgentscopeA2aAutoConfiguration.java#L70-L75)
  - 容器中存在 `ReActAgent.Builder` Bean → `ReActAgentWithBuilderRunner`，见 [`#L77-L82`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-a2a-spring-boot-starter/src/main/java/io/agentscope/spring/boot/a2a/AgentscopeA2aAutoConfiguration.java#L77-L82)
- 自动创建：
  - `AgentScopeA2aServer`：读取 AgentCard 属性、部署属性、执行属性、启用中的 transport、所有 `AgentRegistry` Bean，见 [`#L84-L109`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-a2a-spring-boot-starter/src/main/java/io/agentscope/spring/boot/a2a/AgentscopeA2aAutoConfiguration.java#L84-L109)
  - `AgentCardController`：`GET /.well-known/agent-card.json`，见 [`AgentCardController.java#L26-L40`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-a2a-spring-boot-starter/src/main/java/io/agentscope/spring/boot/a2a/controller/AgentCardController.java#L26-L40)
  - `A2aJsonRpcController`：`POST /`，接收 JSON-RPC 请求，流式响应转成 `ServerSentEvent`（event 名 `jsonrpc`），见 [`A2aJsonRpcController.java#L38-L93`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-a2a-spring-boot-starter/src/main/java/io/agentscope/spring/boot/a2a/controller/A2aJsonRpcController.java#L38-L93)
  - `ServerReadyListener`：Web 服务就绪后调用 `postEndpointReady()`，见 [`#L131-L135`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-a2a-spring-boot-starter/src/main/java/io/agentscope/spring/boot/a2a/AgentscopeA2aAutoConfiguration.java#L131-L135)

### 4.4 Spring Boot 配置属性

属性前缀来自 [`Constants.java#L24-L41`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-a2a-spring-boot-starter/src/main/java/io/agentscope/spring/boot/a2a/properties/Constants.java#L24-L41)：

- `agentscope.a2a.server.*`：`enabled`、`agent-completion-timeout-seconds`、`consumption-completion-timeout-seconds`、`complete-with-message`、`require-inner-message`，见 [`A2aCommonProperties.java#L24-L47`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-a2a-spring-boot-starter/src/main/java/io/agentscope/spring/boot/a2a/properties/A2aCommonProperties.java#L24-L47)
- `agentscope.a2a.server.card.*`：`name`、`description`、`url`、`provider`、`version`、`documentation-url`、`default-input-modes`、`default-output-modes`、`skills`、`security-schemes`、`security`、`icon-url`、`additional-interfaces`、`preferred-transport`，见 [`A2aAgentCardProperties.java#L30-L55`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-a2a-spring-boot-starter/src/main/java/io/agentscope/spring/boot/a2a/properties/A2aAgentCardProperties.java#L30-L55)
- `agentscope.a2a.server.transports.jsonrpc.enabled`：JSON-RPC transport 开关，默认 `true`，见 [`JSONRPCProperties.java#L30-L35`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-a2a-spring-boot-starter/src/main/java/io/agentscope/spring/boot/a2a/properties/JSONRPCProperties.java#L30-L35)
- 部署地址/端口读取 `server.port`、`server.address`、`server.servlet.context-path`，见 [`Constants.java#L37-L41`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-a2a-spring-boot-starter/src/main/java/io/agentscope/spring/boot/a2a/properties/Constants.java#L37-L41)

v1 文档中的最小 Spring Boot 配置示例（[`docs/v1/zh/docs/task/a2a.md#L97-L129`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v1/zh/docs/task/a2a.md#L97-L129)）：

```yaml
agentscope:
  dashscope:
    api-key: your-api-key
  agent:
    name: my-assistant
  a2a:
    server:
      enabled: true
      card:
        name: My Assistant
        description: 基于 AgentScope 的智能助手
```

## 5. Nacos 注册与发现

### 5.1 编程式

- 服务端注册：`NacosA2aRegistry`，见 [`docs/v2/zh/integration/infrastructure/nacos.md#L26-L41`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/infrastructure/nacos.md#L26-L41)
- 客户端发现：`NacosAgentCardResolver`，见 [`#L43-L53`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/integration/infrastructure/nacos.md#L43-L53)
- 也可以把 `NacosAgentRegistry` 注入 `AgentScopeA2aServer`，启动后自动注册，见 v1 文档 [`docs/v1/zh/docs/task/a2a.md#L227-L280`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v1/zh/docs/task/a2a.md#L227-L280)

### 5.2 Spring Boot Starter 方式

- 依赖：`agentscope-a2a-spring-boot-starter` + `agentscope-nacos-spring-boot-starter`
- 配置示例见 v1 文档 [`docs/v1/zh/docs/task/a2a.md#L175-L225`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v1/zh/docs/task/a2a.md#L175-L225)：

```yaml
agentscope:
  a2a:
    server:
      enabled: true
      card:
        name: My Assistant
        description: An intelligent assistant based on AgentScope
    nacos:
      server-addr: ${NACOS_SERVER_ADDRESS:127.0.0.1:8848}
      username: ${NACOS_USERNAME:nacos}
      password: ${NACOS_PASSWORD:nacos}
```

- 自动装配类：[`AgentscopeA2aNacosAutoConfiguration.java`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-nacos-spring-boot-starter/src/main/java/io/agentscope/spring/boot/nacos/AgentscopeA2aNacosAutoConfiguration.java)
  - 只有 `agentscope.a2a.nacos.enabled=true` 时才生效（默认 `false`），见 [`#L55-L64`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-nacos-spring-boot-starter/src/main/java/io/agentscope/spring/boot/nacos/AgentscopeA2aNacosAutoConfiguration.java#L55-L64)
  - 自动提供 `AgentCardResolver`（`NacosAgentCardResolver`）和 `AgentRegistry`（`NacosAgentRegistry`）Bean，见 [`#L104-L135`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-nacos-spring-boot-starter/src/main/java/io/agentscope/spring/boot/nacos/AgentscopeA2aNacosAutoConfiguration.java#L104-L135)
  - 支持 `agentscope.a2a.nacos.registry.*` 与 `agentscope.a2a.nacos.discovery.enabled` 子配置，见 [`AgentScopeA2aNacosProperties.java#L58-L90`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-nacos-spring-boot-starter/src/main/java/io/agentscope/spring/boot/nacos/properties/a2a/AgentScopeA2aNacosProperties.java#L58-L90)

## 6. v2 文档与 v2.0.5 源码的差异（重要）

| 文档写法 | 实际 v2.0.5 代码 | 引用 |
| --- | --- | --- |
| `new WellKnownAgentCardResolver(url, path, headers)` | 构造函数为 `private`，应使用 `WellKnownAgentCardResolver.builder().baseUrl(...).build()` | [`WellKnownAgentCardResolver.java#L37-L121`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-extensions-protocol/agentscope-extensions-a2a/agentscope-extensions-a2a-client/src/main/java/io/agentscope/core/a2a/agent/card/WellKnownAgentCardResolver.java#L37-L121) |
| `AgentScopeA2aServer.builder().agentBuilder(agentBuilder)` | 静态方法 `AgentScopeA2aServer.builder(ReActAgent.Builder)`，无 `agentBuilder(...)` 实例方法 | [`AgentScopeA2aServer.java#L174-L186`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-extensions-protocol/agentscope-extensions-a2a/agentscope-extensions-a2a-server/src/main/java/io/agentscope/core/a2a/server/AgentScopeA2aServer.java#L174-L186) |
| `.transportProperties(new JsonRpcTransportProperties())` | 实例方法是 `.withTransport(TransportProperties)` | [`AgentScopeA2aServer.java#L235-L240`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-extensions-protocol/agentscope-extensions-a2a/agentscope-extensions-a2a-server/src/main/java/io/agentscope/core/a2a/server/AgentScopeA2aServer.java#L235-L240) |
| 文档称 Starter 为 `agentscope-spring-boot-starter-a2a-server` | 实际 artifactId 为 `agentscope-a2a-spring-boot-starter` | [`pom.xml#L27-L29`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/agentscope-extensions/agentscope-spring-boot-starters/agentscope-a2a-spring-boot-starter/pom.xml#L27-L29) |
| 文档链接到 `/v2/zh/docs/quickstart` 查看 A2A | v2 quickstart 文档中未检索到 A2A 章节，完整示例主要在 v1 文档 | [`docs/v2/zh/docs/quickstart.md`](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.5/docs/v2/zh/docs/quickstart.md) |

## 7. 注意事项

1. `AgentScopeA2aServer` 不监听端口，需要 Web 框架把请求转发给 `TransportWrapper`；Spring Boot 用户直接用 starter 即可自动得到 `POST /` 的 JSON-RPC 控制器与 `GET /.well-known/agent-card.json`。
2. 使用 starter 时必须提供 `ReActAgent` Bean 或 `ReActAgent.Builder` Bean，否则 `AgentRunner` 自动装配条件不满足。
3. 协议文档中的 v2 代码片段存在 API 漂移，复制前以源码为准（见第 6 节）。
4. 客户端 `A2aAgent` 不会轮询未完成任务；需要异步等待时由调用方基于任务 id 自行处理。
5. Nacos Spring Boot 自动装配默认关闭，需要显式配置 `agentscope.a2a.nacos.enabled=true`。
