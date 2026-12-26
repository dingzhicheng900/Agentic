# 三个 Mock Agent 改造成独立 A2A Agent 实施计划

中央总控配套 · 实施计划 · 2026 年 12 月 26 日

## 1. 目标与范围

把 `mastercontrol` 中进程内的三个 Mock Agent 改造成三个可独立启动的 A2A 服务端，并同步改造 `mastercontrol`，让它通过真实 A2A 协议调用这三个服务。

| 原 Mock | 新 Agent | 端口 |
| --- | --- | --- |
| `MockOrderAgent` | `order-agent` | 18101 |
| `MockExpressAgent` | `express-agent` | 18111 |
| `MockMeetingRoomAgent` | `meeting-room-agent` | 18121 |

本轮目标：

- 每个 Agent 是一个独立 Maven 工程、独立 Spring Boot 进程、独立端口。
- 每个 Agent 启动时只启用一种 A2A 协议版本，通过配置在 `0.2.5`、`0.3`、`1.0` 之间切换。
- 三个协议版本都使用官方 A2A Java SDK，不降级为手写协议层。
- 三个 Agent 使用真实 LLM 生成思考过程和正文，流式输出并透传。
- `mastercontrol` 改为通过 A2A 客户端调用远端 Agent，并按 Agent 分配协议版本：
  - `order` → `0.2.5`
  - `express` → `0.3`
  - `meeting-room` → `1.0`
- `mastercontrol` 新增 SSE 流式接口，透传远端 `reasoning` / `answer` 增量，保留原同步接口。

本轮不做：

- 不接入 Nacos 注册与发现。后续注册进 Nacos 时，卡片按当前启用的协议版本生成即可。
- 不做认证、推送通知、任务持久化、多轮 `input-required`、写操作。
- 不改造 `webagent`。

## 2. 关键决策

| 决策项 | 结论 |
| --- | --- |
| Agent 进程形态 | 三个独立 Maven 工程；每个进程只监听一个端口 |
| 协议版本 | 启动时由 `a2a.protocol` 固定为 `0.2.5` / `0.3` / `1.0` 之一，切换只改配置 |
| 协议实现 | 三个协议基座模块，全部基于官方 SDK |
| 0.2.5 兼容性 | 坚持官方 SDK；若与 Boot 4 / Spring AI 2.1 冲突，优先排查并调整依赖版本 |
| 思考过程来源 | 真实 LLM 流式输出；模型不返回 `ReasoningPart` 时，用工具调用前的文本兜底 |
| mastercontrol 调用 | 按 Agent 配置协议版本和地址；三套官方客户端共存 |
| 透传出口 | 新增 `POST /api/graph/stream` SSE 接口；保留 `POST /api/graph/run` |
| 模块位置 | `backend/a2a-agents/` |

## 3. 目录结构

```text
backend/a2a-agents/
├── pom.xml                  # 聚合 POM，统一构建；各 Agent 可用 -f 单独启动
├── a2a-agent-spi/           # 公共契约：AgentChunk、AgentStreamHandler、AgentCardInfo
├── a2a-protocol-025/        # 0.2.5 协议基座
├── a2a-protocol-030/        # 0.3 协议基座
├── a2a-protocol-100/        # 1.0 协议基座
├── order-agent/             # 独立 Spring Boot 应用，端口 18101
├── express-agent/           # 独立 Spring Boot 应用，端口 18111
└── meeting-room-agent/      # 独立 Spring Boot 应用，端口 18121
```

每个 Agent 工程依赖三个协议基座模块，启动时根据 `a2a.protocol` 只装配其中一个。业务逻辑和 LLM 调用只写一份，放在 Agent 工程内。

## 4. 协议基座设计

### 4.1 公共 SPI

`a2a-agent-spi` 只包含跨协议和业务层的少量类型：

```java
public record AgentChunk(String channel, String delta, boolean last) {
}
```

- `channel` 取 `reasoning` 或 `answer`。
- `AgentStreamHandler` 接收用户输入和 `Consumer<AgentChunk>`，负责执行 Agent 并把增量推给协议层。
- `AgentCardInfo` 保存名称、描述、版本、skill、示例等业务无关的卡片信息。

### 4.2 三个基座的共同职责

每个协议基座负责：

- 生成当前版本的 AgentCard。
- 解析 JSON-RPC 信封并分发阻塞/流式方法。
- 把 `AgentChunk` 映射成对应版本的 artifact/event。
- 编码 SSE 响应。
- 维护内存任务状态和取消语义。
- 把官方 SDK 的异常映射为 JSON-RPC 错误响应。

协议基座不包含订单、快递、会议室业务逻辑，也不直接调用 LLM。

### 4.3 0.2.5 基座

依赖：

```xml
<dependency>
    <groupId>io.github.a2asdk</groupId>
    <artifactId>a2a-java-sdk-server-common</artifactId>
    <version>0.2.5.Beta2</version>
</dependency>
<dependency>
    <groupId>io.github.a2asdk</groupId>
    <artifactId>a2a-java-sdk-spec</artifactId>
    <version>0.2.5.Beta2</version>
</dependency>
```

实现要点：

- 手动构造 `DefaultRequestHandler`、`JSONRPCHandler`、`InMemoryTaskStore`、`InMemoryQueueManager`、`InMemoryPushNotificationConfigStore`、`BasePushNotificationSender`，不依赖 Quarkus CDI。
- 卡片路径：`GET /.well-known/agent.json`。
- JSON-RPC 方法：`message/send`、`message/stream`。
- 卡片声明 `protocolVersion: "0.2.5"` 和当前端点 `url`。
- 流式路径使用 `EventQueue`；`TaskUpdater.addArtifact` 没有暴露 `append` 参数，需要直接构造 `TaskArtifactUpdateEvent` 并设置 `append`、`lastChunk`、artifact metadata。
- SSE 帧格式按 0.2.5 官方客户端期望输出，必须用官方 0.2.5 客户端回环验证。

### 4.4 0.3 基座

依赖：

```xml
<dependency>
    <groupId>org.a2aproject.sdk</groupId>
    <artifactId>a2a-java-sdk-server-common</artifactId>
    <version>1.5.1.Final</version>
</dependency>
<dependency>
    <groupId>org.a2aproject.sdk</groupId>
    <artifactId>a2a-java-sdk-transport-jsonrpc</artifactId>
    <version>1.5.1.Final</version>
</dependency>
<dependency>
    <groupId>org.a2aproject.sdk</groupId>
    <artifactId>a2a-java-sdk-compat-0.3-spec</artifactId>
    <version>1.5.1.Final</version>
</dependency>
<dependency>
    <groupId>org.a2aproject.sdk</groupId>
    <artifactId>a2a-java-sdk-compat-0.3-server-conversion</artifactId>
    <version>1.5.1.Final</version>
</dependency>
<dependency>
    <groupId>org.a2aproject.sdk</groupId>
    <artifactId>a2a-java-sdk-compat-0.3-transport-jsonrpc</artifactId>
    <version>1.5.1.Final</version>
</dependency>
```

实现要点：

- 复用 1.0 的 `DefaultRequestHandler` 和 `AgentExecutor`。
- 用 `Convert_v0_3_To10RequestHandler` 包装 1.0 请求处理器，再构造 `JSONRPCHandler_v0_3`。
- 卡片路径：`GET /.well-known/agent-card.json`。
- 卡片声明 `protocolVersion: "0.3.0"`、`preferredTransport: "JSONRPC"` 和当前端点 `url`。
- JSON-RPC 方法：`message/send`、`message/stream`。
- 必须测试 compat 转换层是否完整保留 `append`、`lastChunk` 和 artifact metadata；若 metadata 丢失，需要调整通道标识方式并补充测试。

### 4.5 1.0 基座

依赖：

```xml
<dependency>
    <groupId>org.a2aproject.sdk</groupId>
    <artifactId>a2a-java-sdk-server-common</artifactId>
    <version>1.5.1.Final</version>
</dependency>
<dependency>
    <groupId>org.a2aproject.sdk</groupId>
    <artifactId>a2a-java-sdk-transport-jsonrpc</artifactId>
    <version>1.5.1.Final</version>
</dependency>
```

实现要点：

- 复用 `expressagent` 已验证的模式：`AgentCard`、`DefaultRequestHandler`、`JSONRPCHandler`、`AgentEmitter`、`SseFormatter`。
- 卡片路径：`GET /.well-known/agent-card.json`。
- 卡片通过 `supportedInterfaces` 声明 `JSONRPC` 绑定、当前端点 `url` 和 `protocolVersion: "1.0"`。
- JSON-RPC 方法：`SendMessage`、`SendStreamingMessage`。
- 流式路径调用 `emitter.addArtifact(parts, artifactId, name, metadata, append, lastChunk)`，两个通道各自固定 `artifactId`，metadata 写入 `{"channel":"reasoning"}` 或 `{"channel":"answer"}`。

## 5. Agent 启动与协议切换

### 5.1 配置示例

`order-agent` 的 `application.yml`：

```yaml
server:
  # 服务端口，示例 SERVER_PORT=18101
  port: "${SERVER_PORT:18101}"

a2a:
  # 当前启用的协议版本，可选 0.2.5 / 0.3 / 1.0，示例 A2A_PROTOCOL=0.2.5
  protocol: "${A2A_PROTOCOL:0.2.5}"
  # 对外公布的 JSON-RPC 地址，示例 A2A_PUBLIC_URL=http://127.0.0.1:18101/a2a
  public-url: "${A2A_PUBLIC_URL:http://127.0.0.1:18101/a2a}"

spring:
  ai:
    openai:
      # 模型服务密钥（必填），示例 OPENAI_API_KEY=your-api-key
      api-key: "${OPENAI_API_KEY}"
      # API 根地址（可选），示例 OPENAI_BASE_URL=https://api.openai.com/v1
      base-url: "${OPENAI_BASE_URL:https://api.openai.com/v1}"
      chat:
        # 支持工具调用和思考输出的模型（可选），示例 OPENAI_MODEL=gpt-4.1-mini
        model: "${OPENAI_MODEL:gpt-4.1-mini}"
```

`express-agent` 和 `meeting-room-agent` 使用相同结构，仅端口和默认协议不同：

| Agent | 端口 | 默认协议 |
| --- | --- | --- |
| `order-agent` | 18101 | `0.2.5` |
| `express-agent` | 18111 | `0.3` |
| `meeting-room-agent` | 18121 | `1.0` |

### 5.2 切换协议

只改配置或启动参数：

```bash
mvn -B spring-boot:run -f order-agent/pom.xml -Dspring-boot.run.arguments="--a2a.protocol=1.0"
```

启动时由一个协议选择配置根据 `a2a.protocol` 装配唯一协议基座。配置了不支持的值时启动失败，避免带病运行。

### 5.3 环境变量

三个 Agent 复用 `backend/agent/.env` 的 `OPENAI_API_KEY`、`OPENAI_BASE_URL`、`OPENAI_MODEL`，沿用 `expressagent` 的 `AppEnv` 加载方式。`A2A_PROTOCOL` 和 `A2A_PUBLIC_URL` 可通过环境变量或启动参数覆盖。

## 6. Agent 业务与真实 LLM 流式设计

### 6.1 业务工具

把现有 Mock 数据迁移为三个 Agent 各自的 `@Tool`：

| Agent | 工具 | 输入 | 返回 |
| --- | --- | --- | --- |
| `order-agent` | `queryOrder` | 订单号 | 商品名称与运单号 |
| `express-agent` | `queryExpress` | 运单号 | 物流状态文本 |
| `meeting-room-agent` | `queryMeetingRoom` | 参会人数 | 可用会议室文本 |

返回内容与现有 Mock 保持一致，原有非法输入提示也保留。

### 6.2 流式通道映射

每个 Agent 使用 Spring AI `ChatClient` 流式调用模型，消费 `ChatResponse`：

- `ReasoningPart` 的文本 → `reasoning` 通道。
- 工具调用轮次里的 `TextPart` → `reasoning` 通道，避免模型调工具前说的“我来查一下”混入最终正文；同时作为不返回 `ReasoningPart` 的模型的兜底。
- 最终回答轮次的 `TextPart` → `answer` 通道。

阻塞调用复用同一套模型与工具逻辑，完成后只返回 `answer` artifact；流式调用同时发送 `reasoning` 和 `answer` 两个通道。

### 6.3 测试替身

Agent 测试使用假 `ChatModel`，模拟：

1. 第一轮返回工具调用，并附带 `ReasoningPart` 和工具调用前文本；
2. 第二轮基于工具结果返回最终 `TextPart`。

测试不访问真实模型。

## 7. mastercontrol 改造

### 7.1 配置

新增 A2A 客户端配置：

```yaml
mastercontrol:
  a2a:
    agents:
      order:
        # 远端协议版本，示例 MASTERCONTROL_ORDER_PROTOCOL=0.2.5
        protocol: "${MASTERCONTROL_ORDER_PROTOCOL:0.2.5}"
        # 远端基础地址，示例 MASTERCONTROL_ORDER_BASE_URL=http://127.0.0.1:18101
        base-url: "${MASTERCONTROL_ORDER_BASE_URL:http://127.0.0.1:18101}"
      express:
        protocol: "${MASTERCONTROL_EXPRESS_PROTOCOL:0.3}"
        base-url: "${MASTERCONTROL_EXPRESS_BASE_URL:http://127.0.0.1:18111}"
      meeting-room:
        protocol: "${MASTERCONTROL_MEETING_ROOM_PROTOCOL:1.0}"
        base-url: "${MASTERCONTROL_MEETING_ROOM_BASE_URL:http://127.0.0.1:18121}"
```

配置类放在 `config` 包，使用 `@ConfigurationProperties` 绑定。

### 7.2 远端客户端

新增统一的 `RemoteAgentClient` 接口，按协议版本提供三个实现：

| 协议 | 官方客户端依赖 | 包名 |
| --- | --- | --- |
| 0.2.5 | `io.github.a2asdk:a2a-java-sdk-client:0.2.5.Beta2` 等 | `io.a2a.*` |
| 0.3 | `org.a2aproject.sdk:a2a-java-sdk-compat-0.3-client:1.5.1.Final` 等 | `org.a2aproject.sdk.compat03.*` |
| 1.0 | `org.a2aproject.sdk:a2a-java-sdk-client-transport-jsonrpc:1.5.1.Final` 等 | `org.a2aproject.sdk.*` |

三套依赖包名不同，可以共存于 `mastercontrol`。每个实现负责：

- 从配置的 `base-url` 发现对应版本的 AgentCard。
- 校验卡片协议版本与配置一致。
- 发送流式请求并消费 `reasoning` / `answer` 增量。
- 把远端错误映射为受控中文错误，不把底层异常直接暴露给主模型。

### 7.3 A2aDelegateTool

`A2aDelegateTool` 改为：

- 按登记名查找配置的远端 Agent。
- 调用对应协议的 `RemoteAgentClient`。
- 流式消费远端事件，逐块上报进度。
- 只把完整 `answer` 文本作为工具结果返回主模型。
- 远端失败、超时、未返回正文时返回受控错误文本。

### 7.4 进度事件与 SSE 接口

新增 `POST /api/graph/stream`，请求体与 `/api/graph/run` 相同：

```json
{"question": "查一下订单 1024 的物流"}
```

响应类型为 `text/event-stream`，事件约定：

```text
event: a2a.progress
data: {"agent":"order","channel":"reasoning","delta":"..."}

event: a2a.progress
data: {"agent":"order","channel":"answer","delta":"..."}

event: done
data: {"runId":"...","status":"COMPLETED","answer":"..."}

event: error
data: {"runId":"...","status":"FAILED","detail":"..."}
```

实现方式：

- 使用 `orchestrator.run(question, runId, true)` 和 `AgentRun.events()` 消费事件流。
- 新增独立拦截器实现，在工具执行期间把当前 `ExecutionContext` 放入线程上下文，供 `A2aDelegateTool` 发布自定义 `A2aProgressEvent`。
- `A2aProgressEvent` 实现 `AgentEvent`，通过 `ExecutionContext.getPipeline().publish(...)` 发布。
- Controller 把自定义事件写成 `a2a.progress` SSE 帧，最终写 `done` 或 `error`。
- 原有 `POST /api/graph/run` 保留，仍返回同步最终结果；内部使用同一套远端客户端和工具逻辑，只是不向调用方输出进度帧。

## 8. 测试计划

### 8.1 协议基座与 Agent 模块

每个 Agent 模块按三种配置分别验证：

- `a2a.protocol=0.2.5`：官方 0.2.5 客户端回环。
- `a2a.protocol=0.3`：官方 compat-0.3 客户端回环。
- `a2a.protocol=1.0`：官方 1.0 客户端回环。

每个协议至少覆盖：

- 卡片路径、协议版本、端点声明正确。
- 阻塞调用返回 `COMPLETED` 任务和正文 artifact。
- 流式调用先收到 `reasoning` 分块，再收到 `answer` 分块，最后收到 `COMPLETED`。
- 每个通道 `artifactId` 固定，`append` / `lastChunk` 正确。
- 阻塞响应不包含 `reasoning` 文本。
- 空输入、未知工具参数、未知方法、错误版本头返回受控错误。
- 客户端断开时取消远端流消费。

### 8.2 mastercontrol

- 保留并更新 `GraphControllerTest`：用假模型和假远端客户端验证工具注册、连续委派和结果传递。
- 验证 `order` / `express` / `meeting-room` 分别使用 `0.2.5` / `0.3` / `1.0` 客户端。
- 新增 `/api/graph/stream` 测试：验证 `a2a.progress` 事件顺序、`reasoning` / `answer` 分流、最终 `done` 事件。
- 验证远端失败时 `error` 事件包含 `runId`，同步接口仍返回原有 ProblemDetail。
- 验证未知 Agent、空问题、缺少配置时的错误行为。

### 8.3 端到端手工验证

启动三个 Agent 和 mastercontrol，使用 `curl` 或脚本调用 `/api/graph/stream`，观察：

1. `order` 的思考增量先于正文到达；
2. `order` 返回的运单号被传给 `express`；
3. `meeting-room` 查询结果进入最终回答；
4. 三个 Agent 分别通过 0.2.5、0.3、1.0 协议完成调用。

## 9. 实施顺序

### 阶段一：兼容性 spike

在 `order-agent` 原型中同时引入 0.2.5 官方 SDK、1.0 官方 SDK 和 compat-0.3，验证：

- Maven 依赖解析和 Spring Boot 4 / Spring AI 2.1 启动。
- 0.2.5 的 `DefaultRequestHandler` 和 `JSONRPCHandler` 可手动构造。
- 三套官方客户端可分别回环调用成功。
- 若 0.2.5 与 Boot 4 冲突，记录具体冲突点并调整依赖版本，保持官方 SDK 不变。

### 阶段二：公共层与协议基座

- 实现 `a2a-agent-spi`。
- 实现 `a2a-protocol-025`、`a2a-protocol-030`、`a2a-protocol-100`。
- 为三个基座补协议编码/解码和 SSE 单元测试。

### 阶段三：三个 Agent 工程

- 实现 `order-agent`，接入真实 LLM 和 `queryOrder` 工具。
- 实现 `express-agent`、`meeting-room-agent`。
- 三个模块分别通过三种协议配置的官方客户端回环测试。

### 阶段四：mastercontrol

- 引入三套官方客户端依赖和配置类。
- 实现三个 `RemoteAgentClient`。
- 改造 `A2aDelegateTool`。
- 实现进度事件拦截器和 `/api/graph/stream`。
- 更新并补充测试。

### 阶段五：联调与文档

- 真实模型联调，确认思考过程和正文流式输出。
- 更新 `backend/mastercontrol/README.md`、`backend/a2a-agents/README.md`。
- 补充启动脚本和端口说明。

## 10. 验收标准

- 三个 Agent 可独立启动，分别监听 18101、18111、18121。
- 每个 Agent 通过 `a2a.protocol` 切换 `0.2.5` / `0.3` / `1.0` 后，官方客户端均可完成阻塞和流式调用。
- 流式响应包含 `reasoning` 和 `answer` 两个通道的增量，阻塞响应只包含正文。
- `mastercontrol` 通过远端 A2A 调用三个 Agent，配置版本分别为 0.2.5、0.3、1.0。
- `POST /api/graph/stream` 能实时透传思考和正文增量，并最终返回 `done` 事件。
- 原 `POST /api/graph/run` 行为保持兼容。
- 本轮代码中不包含 Nacos 注册逻辑。

## 11. 风险与应对

| 风险 | 影响 | 应对 |
| --- | --- | --- |
| 0.2.5.Beta2 与 Boot 4 / Spring AI 2.1 运行时冲突 | 协议基座无法启动或流式异常 | 阶段一先做 spike；坚持官方 SDK，必要时调整依赖版本并记录 |
| compat-0.3 转换层丢失 artifact metadata / append | 0.3 流式无法区分思考与正文 | 写契约测试验证；若丢失，调整通道标识方案并保持官方 SDK |
| 真实模型不返回 `ReasoningPart` | 思考通道为空 | 工具调用前文本归入 `reasoning` 通道兜底 |
| 三套客户端依赖冲突 | mastercontrol 编译或运行失败 | 先验证包名隔离；按需把冲突客户端拆到独立适配模块 |
| SSE 事件顺序或线程安全问题 | 前端看到乱序或丢块 | 在 `AgentRun.events()` 消费侧单线程写 SSE；补顺序测试和断连测试 |
| 固定配置与 Agent 实际协议不一致 | 调用失败 | 客户端发现卡片后校验协议版本；后续接 Nacos 时由卡片驱动 |
| 后续 Nacos 注册 | 当前固定配置无法自动发现 | 本轮不做；卡片生成已按协议版本隔离，后续直接注册当前卡片 |

## 12. 参考实现

- [expressagent A2A 1.0 服务端](../../../backend/agent/expressagent/src/main/java/com/dzc/expressagent/a2a/ExpressAgentExecutor.java)
- [expressagent 控制器](../../../backend/agent/expressagent/src/main/java/com/dzc/expressagent/a2a/A2aController.java)
- [webagent A2A 流式客户端](../../../backend/agent/webagent/src/main/java/com/dzc/webagent/a2a/A2aDelegateTool.java)
- [mastercontrol 委派工具](../../../backend/mastercontrol/src/main/java/com/dzc/mastercontrol/agent/A2aDelegateTool.java)
- [mastercontrol 编排配置](../../../backend/mastercontrol/src/main/java/com/dzc/mastercontrol/config/OrchestratorConfig.java)
- [Java 编码规范](../../conventions/java.md)
- [Spring Boot 编码规范](../../conventions/spring-boot.md)
