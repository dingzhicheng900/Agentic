# A2A Agents · 三个独立可切换协议的示例智能体

本目录包含三个可独立启动的 A2A 服务端与三个协议基座。每个 Agent 是一个独立 Spring Boot 进程，启动时由 `a2a.protocol` 固定启用 `0.2.5`、`0.3` 或 `1.0` 之一，全部基于官方 A2A Java SDK。

| Agent 模块 | 端口 | 默认协议 | 工具 | 数据 |
| --- | --- | --- | --- | --- |
| `order-agent` | 18101 | `0.2.5` | `queryOrder` | 订单 1024 / 2048 → 商品与运单号 |
| `express-agent` | 18111 | `0.3` | `queryExpress` | 运单 SF073921 / YT006518 → 物流状态 |
| `meeting-room-agent` | 18121 | `1.0` | `queryMeetingRoom` | 按参会人数筛选松厅 / 竹厅 |

## 模块结构

```text
backend/a2a-agents/
├── pom.xml                  # 聚合 POM，统一构建；各 Agent 可用 -f 单独启动
├── a2a-agent-spi/           # 公共契约：AgentChunk、AgentStreamHandler、AgentCardInfo
├── a2a-agent-registry/      # 公共 Nacos 3 注册：按当前协议生成 AgentCard 并注册端点
├── a2a-protocol-025/        # 0.2.5 基座：手动装配 SDK 处理器，卡片 /.well-known/agent.json
├── a2a-protocol-030/        # 0.3 基座：compat-0.3 转换层，卡片 /.well-known/agent-card.json
├── a2a-protocol-100/        # 1.0 基座：卡片 /.well-known/agent-card.json
├── order-agent/             # 独立应用，端口 18101
├── express-agent/           # 独立应用，端口 18111
└── meeting-room-agent/      # 独立应用，端口 18121
```

每个 Agent 依赖三个协议基座，启动时只有匹配 `a2a.protocol` 的基座会装配控制器与处理器；配置了不支持的值时启动失败。

## 环境变量

三个 Agent 通过 `application.yml` 的 `spring.config.import` 复用 `backend/agent/.env` 的 `OPENAI_API_KEY`、`OPENAI_BASE_URL`、`OPENAI_MODEL` 与 `NACOS_*`（在 `backend/a2a-agents` 目录启动，或设置宿主环境变量 / 启动参数覆盖，二者优先）。`OPENAI_BASE_URL` 不要带末尾斜杠。

| 变量 | 说明 | 示例 |
| --- | --- | --- |
| `OPENAI_API_KEY` | 模型服务密钥（必填） | `your-api-key` |
| `OPENAI_BASE_URL` | OpenAI 兼容端点根地址（可选） | `https://api.openai.com/v1` |
| `OPENAI_MODEL` | 支持工具调用与思考输出的模型（可选） | `gpt-4.1-mini` |
| `A2A_PROTOCOL` | 当前启用的协议版本，可选 `0.2.5` / `0.3` / `1.0` | `0.2.5` |
| `A2A_PUBLIC_URL` | 卡片中对外公布的 JSON-RPC 地址 | `http://127.0.0.1:18101/a2a` |
| `SERVER_PORT` | 服务端口 | `18101` |
| `NACOS_SERVER_ADDR` | Nacos 3.3.1 服务地址；留空则跳过注册，仅提供本地端点 | `127.0.0.1:8848` |
| `NACOS_GRPC_PORT_OFFSET` | Nacos gRPC 端口偏移 | `1000` |
| `NACOS_NAMESPACE` | 命名空间 ID，留空为 public；与总控保持一致 | `a2a-demo` |
| `NACOS_USERNAME` / `NACOS_PASSWORD` | Nacos 认证信息 | `nacos` / `your-password` |

## Nacos 3 注册

配置 `NACOS_SERVER_ADDR` 后，每个 Agent 启动时把当前协议对应的 AgentCard 注册到 Nacos 3.3.1 AI Registry，并以 `SERVICE` 类型注册 `/a2a` JSONRPC 运行时端点；停机时先注销端点再关闭客户端。卡片同时携带旧字段 `url` / `preferredTransport` / `protocolVersion` 和 1.0 风格的 `supportedInterfaces`，总控据此选择 0.2.5 / 0.3 / 1.0 客户端。

- 启动顺序：Nacos → 三个 Agent → `mastercontrol`；
- 注册失败会阻断 Agent 启动，避免进程看似运行但总控发现不了；
- 修改端口或对外地址时，同步设置 `A2A_PUBLIC_URL`，卡片与注册端点都从它解析；
- 现有 `backend/agent/expressagent` 也注册了 `express-agent`，同时运行两套示例时使用独立 `NACOS_NAMESPACE`。

## 构建与测试

使用 JDK 21 与 Maven，在 `backend/a2a-agents` 目录执行：

```bash
mvn -B test          # 三个 Agent 各自按三种协议配置用官方客户端回环
mvn -B package       # 构建可执行 JAR
```

## 启动

提供一键启动脚本（首次运行会自动打包，PID 与日志写入 `logs/`）：

```bash
./start-agents.sh     # Git Bash / Linux / macOS
./start-agents.ps1    # Windows PowerShell
./stop-agents.sh      # 停止三个 Agent
```

脚本默认以 `0.2.5` / `0.3` / `1.0` 启动三个 Agent，可用环境变量覆盖：

```bash
ORDER_AGENT_PROTOCOL=1.0 EXPRESS_AGENT_PROTOCOL=0.2.5 MEETING_ROOM_AGENT_PROTOCOL=0.3 ./start-agents.sh
```

也可以分别手动启动（或只启动需要的）：

```bash
java -jar order-agent/target/order-agent-1.0-SNAPSHOT.jar
java -jar express-agent/target/express-agent-1.0-SNAPSHOT.jar
java -jar meeting-room-agent/target/meeting-room-agent-1.0-SNAPSHOT.jar
```

单独用 Maven 启动并切换协议：

```bash
mvn -B spring-boot:run -f order-agent/pom.xml -Dspring-boot.run.arguments="--a2a.protocol=1.0"
```

## 端口说明

| 进程 | 默认端口 | 默认协议 | 修改方式 |
| --- | --- | --- | --- |
| `order-agent` | 18101 | `0.2.5` | `SERVER_PORT` 环境变量或 `--server.port=...` |
| `express-agent` | 18111 | `0.3` | `SERVER_PORT` 环境变量或 `--server.port=...` |
| `meeting-room-agent` | 18121 | `1.0` | `SERVER_PORT` 环境变量或 `--server.port=...` |
| `mastercontrol` | 18090 | — | `--server.port=...` |

修改端口时，同步设置 `A2A_PUBLIC_URL`（如 `http://127.0.0.1:18201/a2a`），卡片中的 `url` 与注册端点都会随之更新；总控从 Nacos 卡片自动发现，无需改静态地址。

切换协议后卡片路径与 JSON-RPC 方法名随协议版本变化：

| 协议 | 卡片路径 | JSON-RPC 方法 | 事件标识 |
| --- | --- | --- | --- |
| `0.2.5` | `/.well-known/agent.json` | `message/send`、`message/stream` | `artifact-update` / `status-update` |
| `0.3` | `/.well-known/agent-card.json` | `message/send`、`message/stream` | `artifact-update` / `status-update` |
| `1.0` | `/.well-known/agent-card.json` | `SendMessage`、`SendStreamingMessage` | `taskArtifactUpdate` / `taskStatusUpdate` |

## 流式通道约定

- 每个通道（`reasoning` / `answer`）各自固定 `artifactId`，artifact metadata 写入 `{"channel":"reasoning"}` 或 `{"channel":"answer"}`。
- 首块 `append=false`，后续块 `append=true`；每个通道最后一块 `lastChunk=true`。
- `reasoning` 通道来自模型 `ReasoningPart`；工具调用轮次的文本也归入 `reasoning`，作为不返回 `ReasoningPart` 的模型兜底。
- 最终回答轮次的文本归入 `answer`；阻塞调用只返回 `answer` artifact，不包含思考文本。

## 代码入口

- 公共契约：[a2a-agent-spi](a2a-agent-spi/src/main/java/com/dzc/a2aagents/spi/AgentStreamHandler.java)
- 0.2.5 基座：[A2a025Configuration](a2a-protocol-025/src/main/java/com/dzc/a2aagents/protocol025/A2a025Configuration.java)、[A2a025Controller](a2a-protocol-025/src/main/java/com/dzc/a2aagents/protocol025/A2a025Controller.java)
- 0.3 基座：[A2a030Configuration](a2a-protocol-030/src/main/java/com/dzc/a2aagents/protocol030/A2a030Configuration.java)、[A2a030Controller](a2a-protocol-030/src/main/java/com/dzc/a2aagents/protocol030/A2a030Controller.java)
- 1.0 基座：[A2a100Configuration](a2a-protocol-100/src/main/java/com/dzc/a2aagents/protocol100/A2a100Configuration.java)、[A2a100Controller](a2a-protocol-100/src/main/java/com/dzc/a2aagents/protocol100/A2a100Controller.java)
- 订单 Agent 业务：[OrderAgentHandler](order-agent/src/main/java/com/dzc/a2aagents/order/agent/OrderAgentHandler.java)、[OrderTools](order-agent/src/main/java/com/dzc/a2aagents/order/agent/OrderTools.java)
