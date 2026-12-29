# a2a-sdk

`a2a-sdk` 为 Spring Boot 应用提供 A2A 1.0 服务端和可选的 Nacos 3 注册与发现。业务应用定义一张 `AgentCard`，实现 `AgentStreamHandler`，再用 `A2aAgent` 把两者绑定。SDK 负责卡片查询、JSON-RPC 消息和 SSE 事件流。

**第一次接入请看 [Example · 用 Spring Boot 接入一个回显 Agent](EXAMPLE.md)**。文档包含完整 Maven 工程所需的文件、可直接执行的 PowerShell 请求、预期响应，以及多 Agent 和 Nacos 的接入步骤。本机验证无需模型、数据库或 Nacos。

## 选择模块

`com.dzc:a2a-sdk` 是聚合 POM。应用按用途引入下列子模块，`server` 和 `nacos` 都会传递引入 `core`，两者互不依赖。

| 目标 | Maven artifactId | 应用需要提供 |
| --- | --- | --- |
| 单独实现业务逻辑 | [a2a-sdk-core](a2a-sdk-core/ARCHITECTURE.md) | 实现 `AgentStreamHandler`，无需 Spring、Nacos 或官方 A2A SDK |
| 对外提供 HTTP 服务 | [a2a-sdk-server](a2a-sdk-server/ARCHITECTURE.md) | Spring MVC 应用与 Servlet 容器、`@EnableA2aServer`、至少一个 `A2aAgent` Bean |
| 向 Nacos 注册 | [a2a-sdk-nacos](a2a-sdk-nacos/ARCHITECTURE.md) | `@EnableNacosA2aRegistry` 和至少一个官方 `AgentCard` Bean |
| 从 Nacos 发现远端 Agent | [a2a-sdk-nacos](a2a-sdk-nacos/ARCHITECTURE.md) | `@EnableNacosA2aDiscovery`，注入 `NacosAgentCatalog` |

提供 HTTP 服务且需要注册时，同时引入 `a2a-sdk-server` 和 `a2a-sdk-nacos`。只做发现的应用可以单独引入 `a2a-sdk-nacos`。目录返回卡片，发送消息由调用方负责。

三个子模块的 Maven `groupId` 均为 `com.dzc`，当前版本为 `1.0-SNAPSHOT`。继承 [父 POM](../pom.xml) 的工程可省略依赖版本，完整写法见 [Example 的 pom.xml](EXAMPLE.md#pomxml)。

## 构建与测试

使用 JDK 21 和 Maven，以下命令均在 `backend/agent` 目录执行。父工程指定 Spring Boot `4.2.0`、官方 A2A Java SDK `1.5.1.Final` 和 Nacos Client `3.3.1`。

仅运行 SDK 测试时，执行以下命令。测试使用本地模拟对象，无需连接 Nacos。

```powershell
mvn -B -f a2a-sdk/pom.xml test
```

[ExpressAgent](../expressagent/README.md) 和 Example 独立构建。首次接入或修改 SDK 后，先安装父 POM 和 SDK 到本机 Maven 仓库。`install` 也会运行 SDK 测试。

```powershell
mvn -B -N install
mvn -B -f a2a-sdk/pom.xml install
```

WebAgent 已在父工程的 `<modules>` 中，执行 `mvn -B test -pl webagent -am` 会同时构建它依赖的 SDK 模块。WebAgent 的数据库集成测试有额外的环境要求，见 [仓库测试指南](../../../AGENTS.md#testing-guidelines)。

## 发布 Agent

1. 在 Spring 配置类上加 `@EnableA2aServer`。按 [ExpressAgentConfig](../expressagent/src/main/java/com/dzc/expressagent/config/ExpressAgentConfig.java) 的方式创建 `org.a2aproject.sdk.spec.AgentCard`，在 `supportedInterfaces` 中声明 JSONRPC 接口和协议版本 `1.0`。
2. 实现 [AgentStreamHandler](a2a-sdk-core/src/main/java/com/dzc/a2a/core/AgentStreamHandler.java)，再为每个 Agent 声明一个返回 `new A2aAgent(card, handler)` 的 `@Bean`。有多张卡片时用 `@Qualifier` 指定对应的卡片 Bean。
3. 让卡片中的接口 URL 指向调用方实际可达的 POST 地址。`a2a.public-url` 是 Example 和 ExpressAgent 读取的业务配置，SDK 通过卡片获取地址。即使只有一个 Agent，地址也要包含 `/agents/{agentId}`。

`agentId` 取 `AgentCard.name`，必须匹配 `[A-Za-z0-9][A-Za-z0-9._-]*`，在同一应用内唯一。每个 Agent 独享内存任务存储、事件总线和 JSON-RPC 处理器，共用虚拟线程池。应用重启后内存任务不会保留。

### HTTP 接口

| 请求 | 用途 | 成功响应 |
| --- | --- | --- |
| `GET /agents/{agentId}/.well-known/agent-card.json` | 读取卡片 | JSON，包含 `supportedInterfaces` 和 `capabilities` |
| `POST /agents/{agentId}/a2a` | `SendMessage` | JSON，从 `result.task.artifacts` 读取正文 |
| `POST /agents/{agentId}/a2a` | `SendStreamingMessage` | SSE，从 `result.artifactUpdate` 读取增量，从 `result.statusUpdate` 读取任务状态 |

POST 请求使用 `Content-Type: application/json` 和 `A2A-Version: 1.0`。请求体是单个 JSON-RPC 2.0 对象，`method` 决定响应形式。当前只支持表中两种方法。请求与结果字段见 [Example 的验证步骤](EXAMPLE.md#3-启动并验证)。

### 处理器约定

- `answer(userInput)` 返回完整、非空白的正文。多个输入文本片段以换行连接后传给处理器。
- `stream(userInput, consumer)` 在返回前按顺序推送 `AgentChunk(channel, delta, last)`。至少推送一块 `answer`，可选 `reasoning`。`delta` 不能为 `null` 或空串，每个通道最后一块标记 `last=true`。
- 同一通道复用一个 `artifactId`，首块 `append=false`，后续块 `append=true`。调用方按 `artifact.metadata.channel` 区分通道，按任务终态判断是否成功。
- 业务失败可抛 `AgentException`，异常消息会传给调用方，只填写可公开的内容。空白输入、空白回答或流式缺少正文也会导致任务失败。

流式与阻塞响应的 artifact 都携带 `metadata.channel`（取值 `reasoning` 或 `answer`）。该字段是本 SDK 的私有约定，不属于 A2A 1.0 标准。仓库内调用方（如 WebAgent）据此拆分思考与正文；对接不写该字段的外部 Agent 时，调用方应把缺失 `channel` 的 artifact 一律按 `answer` 处理。

### 服务端配置

[A2aServerProperties](a2a-sdk-server/src/main/java/com/dzc/a2a/server/config/A2aServerProperties.java) 绑定以下三个属性。两个超时值以秒为单位，设为零或负数时使用默认值。

| 配置键 | 默认值 | 作用 |
| --- | --- | --- |
| `a2a.authorization-required` | `false` | 是否要求任务授权 |
| `a2a.agent-completion-timeout-seconds` | `120` | 等待 Agent 完成任务的时长 |
| `a2a.consumption-completion-timeout-seconds` | `120` | 等待流式事件消费完成的时长 |

当前 [请求上下文](a2a-sdk-server/src/main/java/com/dzc/a2a/server/a2a/A2aJsonRpcSupport.java) 使用匿名用户，服务端没有装配任务授权提供方。仅开启授权开关无法完成身份认证。Example 仅供本机使用。

## Nacos 注册与发现

两端都通过 [NacosRegistryProperties](a2a-sdk-nacos/src/main/java/com/dzc/a2a/nacos/config/NacosRegistryProperties.java) 读取 `a2a.nacos.*`。下表的 `NACOS_*` 是应用在 YAML 中映射的环境变量，完整配置见 [Example](EXAMPLE.md#通过-nacos-注册与发现)。

| 配置键（省略 `a2a.nacos.`） | 环境变量 | 默认行为 |
| --- | --- | --- |
| `server-addr` | `NACOS_SERVER_ADDR` | 留空时跳过注册和发现，保留 HTTP 直连 |
| `grpc-port-offset` | `NACOS_GRPC_PORT_OFFSET` | `1000` |
| `namespace` | `NACOS_NAMESPACE` | 留空使用 `public`，两端应使用相同的命名空间 ID |
| `username` | `NACOS_USERNAME` | `nacos` |
| `password` | `NACOS_PASSWORD` | 留空时不传密码 |

**注册方**收集全部 `AgentCard` Bean。即使服务地址留空，启用注册注解也要求至少一张卡片。

- 启动时，[注册器](a2a-sdk-nacos/src/main/java/com/dzc/a2a/nacos/registry/NacosAgentRegistrar.java) 按 `name + version` 检查重复，从 `supportedInterfaces[0]` 读取协议绑定、主机、端口和路径，登记 `SERVICE` 端点。停机时逐张注销端点并关闭客户端。
- 单张卡片注册或注销遇到 `NacosException` 时，注册器会记录日志并继续处理下一张。客户端创建或卡片校验失败仍可能导致启动失败。

**调用方**通过 [NacosAgentCatalog](a2a-sdk-nacos/src/main/java/com/dzc/a2a/nacos/discovery/NacosAgentCatalog.java) 的 `snapshot()` 获取 `Map<String, AgentCard>`，键为 Nacos 登记名。参考 WebAgent 的 [NacosConfig](../webagent/src/main/java/com/dzc/webagent/config/NacosConfig.java) 和 [A2aDelegateTool](../webagent/src/main/java/com/dzc/webagent/a2a/A2aDelegateTool.java)。

- 未配置服务地址时，`isEnabled()` 为 `false`，`snapshot()` 返回空表。
- 目录只保留协议版本为 `1.0` 或 `1.0.x` 的 JSONRPC 接口。允许 HTTPS，HTTP 仅允许 `127.0.0.1`、`localhost` 和 `[::1]`。地址不能包含用户信息、查询参数或片段。没有合格接口的卡片会被跳过。
- 启动时预热一次，预热失败会告警。没有成功加载过快照时，读取会重试，若 Nacos 读取仍失败则抛出 `NacosAgentCatalog.A2aCatalogException`。
- 快照有效期为 5 分钟，过期后由下一次读取触发刷新。此时若 Nacos 读取失败，返回上次成功加载的快照。

仓库内三个应用的启用与失败语义：

| 应用 | 未配置 `server-addr` | 已配置但注册或读取失败 |
| --- | --- | --- |
| WebAgent | `a2a_delegate` 工具与名单中间件不注册，委派能力整体禁用 | 目录抛 `A2aCatalogException`，名单渲染占位提示、工具返回不可用文案 |
| ExpressAgent | 跳过注册，保持本地直连 | 单张注册失败记日志继续启动；客户端创建或卡片校验失败仍可能启动失败 |
| mastercontrol | 启动失败（`NACOS_SERVER_ADDR` 必填） | 发现为空或不可达即启动失败 |

mastercontrol 是独立工程（`backend/mastercontrol`），自带 Nacos 配置并直接使用官方 A2A Java SDK 客户端，不依赖本 SDK。

## 常见问题

| 现象 | 检查项 |
| --- | --- |
| 卡片或消息端点返回 HTTP 404 | 核对路径中的 `agentId` 和 `AgentCard.name`，确认已声明对应的 `A2aAgent` Bean |
| HTTP 200 但没有正文 | 查看 JSON 或 SSE 的 `error` 对象和任务状态。`-32009` 常见于遗漏 `A2A-Version: 1.0`，`-32601` 表示不支持该方法，`-32602` 表示参数无效或输入为空白 |
| 流式调用没有完整回答 | 确认 `stream` 返回前发出了 `answer` 分块，按 `artifactId` 拼接增量，并检查任务终态 |
| 直连成功，目录中找不到 Agent | 先看注册日志和命名空间，再核对首个接口的 URL、发现过滤规则及快照有效期。跨主机使用局域网 HTTP 地址会被过滤 |
