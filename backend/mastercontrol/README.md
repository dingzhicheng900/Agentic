# MasterControl · 动态委派示例

一次请求对应一次独立运行。总控使用 Spring AI Agent 0.8.1 的 `ModelGraphAgent` 和自定义委派图。模型可以直接回复、追问，或调用唯一的工具 `a2a_delegate(agent, task, finalTask)`。

- 还需要继续查询或综合分析时，模型设置 `finalTask=false`，工具结果返回模型。
- 最后一次委派设置 `finalTask=true`。同轮多个工具按顺序执行，整批完成后只检查最后一个调用的标记。本次运行所有委派都成功且返回非空正文时，末尾的 `true` 让图直接结束，省去总结调用。
- 例如查询订单物流时，先查订单用 `false`，再查物流用 `true`，总控调用两次模型。独立的订单和会议室查询可以在同一轮完成。发生过委派失败时，由模型继续处理并说明缺失信息。最终标记由模型根据任务预判，图不会自行判断自然语言回答是否解决了所有问题。

三个下游是独立启动的 A2A 服务端（见 [backend/a2a-agents](../a2a-agents/README.md)）。每个 Agent 启动时向 Nacos 3.3.1 AI Registry 注册 AgentCard 与 JSONRPC 端点，总控启动时从 Nacos 发现这些卡片，再按卡片中的名称、描述、技能、协议版本与地址委派：

| 卡片名称 | 默认协议 | 默认端点 | 对应 Agent |
| --- | --- | --- | --- |
| `order-agent` | `0.2.5` | `http://127.0.0.1:18101/a2a` | `order-agent` |
| `express-agent` | `0.3` | `http://127.0.0.1:18111/a2a` | `express-agent` |
| `meeting-room-agent` | `1.0` | `http://127.0.0.1:18121/a2a` | `meeting-room-agent` |

总控不再支持静态地址兜底：`NACOS_SERVER_ADDR` 未配置、Nacos 连接失败或启动时没有发现任何可用卡片，都会直接启动失败。

## 启动

使用 JDK 21 和 Maven，在 `backend/mastercontrol` 目录执行。测试使用本地模拟模型与模拟远端，无需密钥。

```powershell
mvn -B clean verify
```

实际运行需要先启动 Nacos 3.3.1，再启动三个 A2A Agent，最后启动总控：

```bash
# 1. 启动本机 Nacos 3.3.1（默认 127.0.0.1:8848，gRPC 端口偏移 1000）

# 2. 在 backend/a2a-agents 下启动三个 Agent（默认协议 0.2.5 / 0.3 / 1.0，端口 18101 / 18111 / 18121）
./start-agents.sh

# 3. 在 backend/mastercontrol 下启动总控（默认端口 18090）
./start-mastercontrol.sh
# 或手动：mvn -B spring-boot:run
```

PowerShell 环境使用 `start-agents.ps1` 与 `start-mastercontrol.ps1`。脚本的 PID 与日志写入各自目录的 `logs/`。

总控需要支持工具调用的 OpenAI 兼容模型。将本目录的 `.env.example` 复制为 `.env`，填写 `OPENAI_API_KEY`、`OPENAI_BASE_URL`、`OPENAI_MODEL` 和 `NACOS_*`，或直接设置同名环境变量。地址填 API 根路径，如 `https://api.openai.com/v1`。不要提交密钥。

Nacos 配置项见 [application.yml](src/main/resources/application.yml)：

| 环境变量 | 说明 | 示例 |
| --- | --- | --- |
| `NACOS_SERVER_ADDR` | Nacos 服务地址，必填 | `127.0.0.1:8848` |
| `NACOS_GRPC_PORT_OFFSET` | Nacos gRPC 端口偏移 | `1000` |
| `NACOS_NAMESPACE` | 命名空间 ID，留空为 public；与三个 Agent 保持一致 | `a2a-demo` |
| `NACOS_USERNAME` / `NACOS_PASSWORD` | Nacos 认证信息，按服务端配置填写 | `nacos` / `your-password` |

> 现有 `backend/agent/expressagent` 也注册了同名 `express-agent`。同时运行两套示例时，请为 `mastercontrol` 和 `backend/a2a-agents` 设置独立的 `NACOS_NAMESPACE`，避免卡片互相覆盖。

## 对话页面

启动总控后打开 <http://127.0.0.1:18090/>（或你实际配置的端口），即可在浏览器里直接提问：

- 页面位于 `src/main/resources/static/index.html`，由 Spring Boot 静态资源直接提供，无需前端构建；
- 调用 `POST /api/graph/stream`，按智能体卡片实时展示 `reasoning` / `answer` 流式增量；
- 仅在 `done.answer` 有内容时展示补充回答，失败时展示 `error` 事件与 `runId`；
- 页面内置三个示例问题，Enter 发送、Shift+Enter 换行。

> 页面只展示效果，实际运行前仍需先启动三个远端 A2A Agent。

## 试一次连续委派

同步接口直接结束时按委派顺序返回各次查询原文，以空行分隔。若由模型结束，则返回模型的回答。

```powershell
$body = @{ question = "查一下订单 1024 的物流，再帮我看看 10 人能用哪个会议室。" } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:18090/api/graph/run" `
  -ContentType "application/json; charset=utf-8" -Body ([Text.Encoding]::UTF8.GetBytes($body))
```

响应包含 `runId`、`status` 和 `answer`。按 `runId` 查看控制台的工具入参和结果。

流式接口实时透传远端 Agent 的思考与正文增量：

```powershell
curl.exe -N -X POST "http://127.0.0.1:18090/api/graph/stream" `
  -H "Content-Type: application/json; charset=utf-8" `
  --data-binary "@question.json"
```

响应为 `text/event-stream`，事件约定：

```text
event: a2a.progress
data: {"agent":"order-agent","channel":"reasoning","delta":"..."}

event: a2a.progress
data: {"agent":"order-agent","channel":"answer","delta":"..."}

event: done
data: {"runId":"...","status":"COMPLETED","answer":""}

event: error
data: {"runId":"...","status":"FAILED","detail":"..."}
```

`a2a.progress` 的 `agent` 取卡片名称 `order-agent` / `express-agent` / `meeting-room-agent`，`channel` 取 `reasoning` / `answer`。思考增量只用于透传展示。客户端应保留已收到的正文，直接结束时 `done.answer` 只补发未透传的部分，已全部透传时为空字符串。模型直接回答、追问或综合分析时，`done.answer` 包含模型生成的文本。

## 错误与数据依赖

- 远端失败、超时、协议版本不匹配或未返回正文时，`a2a_delegate` 返回受控中文提示，不把底层异常暴露给主模型。
- 未在 Nacos 发现该卡片、卡片没有可用 JSONRPC 协议接口或不支持的协议版本，同样返回受控提示。
- 验证数据依赖时，可以把订单号换成 2048，检查 `express-agent` 收到的运单号是否跟着改变。也可直接问“运单 SF073921 到哪了”，观察模型能否跳过订单查询。实际调用顺序取决于模型，应用没有预设固定业务路线。

| 卡片名称 | task 参数 | 示例结果 |
| --- | --- | --- |
| `order-agent` | 订单号 `1024` 或 `2048` | 分别返回运单号 `SF073921` 或 `YT006518` |
| `express-agent` | 完整运单号 | 分别为正在派送或已到分拨中心 |
| `meeting-room-agent` | 参会人数，如 `10` | 按容量筛选松厅（6 人）与竹厅（12 人），只查容量 |

## 代码入口

- [总控与模型指令](src/main/java/com/dzc/mastercontrol/config/OrchestratorConfig.java) 把 Nacos 发现名单写进系统提示，并注册日志与进度上下文拦截器。
- [委派图](src/main/java/com/dzc/mastercontrol/agent/DelegationGraph.java) 决定工具执行后直接返回原文还是继续调用模型。
- [Nacos 发现目录](src/main/java/com/dzc/mastercontrol/a2a/NacosAgentCatalog.java) 启动时扫描 A2A 卡片并生成不可变快照。
- [卡片映射](src/main/java/com/dzc/mastercontrol/a2a/NacosCardMapper.java) 把 Nacos 卡片映射成协议接口与客户端 base URL。
- [工具调用日志拦截器](src/main/java/com/dzc/mastercontrol/interceptor/ToolCallLoggingInterceptor.java) 按 `runId` 记录工具名称、入参和返回结果。
- [进度上下文拦截器](src/main/java/com/dzc/mastercontrol/interceptor/A2aProgressContextInterceptor.java) 在工具执行期间暴露当前 `ExecutionContext`，供委派工具发布进度事件。
- [通用委派工具](src/main/java/com/dzc/mastercontrol/agent/A2aDelegateTool.java) 按卡片名称调用远端 A2A Agent，并上报进度。
- [远端客户端](src/main/java/com/dzc/mastercontrol/a2a/RemoteAgentRegistry.java) 按卡片接口协议分发到 0.2.5 / 0.3 / 1.0 三个官方客户端适配。
- [接口测试](src/test/java/com/dzc/mastercontrol/controller/GraphControllerTest.java) 在本地模拟模型与远端，验证工具注册、连续委派、结果传递与 SSE 事件顺序。
- [协议分发测试](src/test/java/com/dzc/mastercontrol/a2a/RemoteAgentRegistryTest.java) 验证卡片名称、协议接口与地址的分发及错误分支。

原七节点示例及暂停、恢复接口可在 Git 历史 `2381cbc` 中查看。
