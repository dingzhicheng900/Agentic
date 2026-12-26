# MasterControl · 动态委派示例

一次请求对应一次独立运行。总控使用 Spring AI Agent 0.8.1 的 `ModelGraphAgent` 和 `ToolCallLoop`。模型可以直接回复、追问，或反复调用唯一的工具 `a2a_delegate(agent, task)`。每次工具结果都会返回模型，由模型决定是否继续、如何传参。

三个下游是独立启动的 A2A 服务端（见 [backend/a2a-agents](../a2a-agents/README.md)），总控通过官方 A2A 客户端按配置的协议版本调用：

| 登记名 | 默认协议 | 默认地址 | 对应 Agent |
| --- | --- | --- | --- |
| `order` | `0.2.5` | `http://127.0.0.1:18101` | `order-agent` |
| `express` | `0.3` | `http://127.0.0.1:18111` | `express-agent` |
| `meeting-room` | `1.0` | `http://127.0.0.1:18121` | `meeting-room-agent` |

## 启动

使用 JDK 21 和 Maven，在 `backend/mastercontrol` 目录执行。测试使用本地模拟模型与模拟远端，无需密钥。

```powershell
mvn -B clean verify
```

实际运行需要先启动三个 A2A Agent，再启动总控：

```bash
# 在 backend/a2a-agents 下启动三个 Agent（默认协议 0.2.5 / 0.3 / 1.0，端口 18101 / 18111 / 18121）
./start-agents.sh

# 在 backend/mastercontrol 下启动总控（默认端口 18090）
./start-mastercontrol.sh
# 或手动：mvn -B spring-boot:run
```

PowerShell 环境使用 `start-agents.ps1` 与 `start-mastercontrol.ps1`。脚本的 PID 与日志写入各自目录的 `logs/`。

总控需要支持工具调用的 OpenAI 兼容模型。将本目录的 `.env.example` 复制为 `.env`，填写 `OPENAI_API_KEY`、`OPENAI_BASE_URL` 和 `OPENAI_MODEL`，或直接设置同名环境变量。地址填 API 根路径，如 `https://api.openai.com/v1`。不要提交密钥。

远端配置可用环境变量覆盖，默认值见 [application.yml](src/main/resources/application.yml)：

| 环境变量 | 说明 | 示例 |
| --- | --- | --- |
| `MASTERCONTROL_ORDER_PROTOCOL` / `MASTERCONTROL_ORDER_BASE_URL` | 订单 Agent 协议版本与基础地址 | `0.2.5` / `http://127.0.0.1:18101` |
| `MASTERCONTROL_EXPRESS_PROTOCOL` / `MASTERCONTROL_EXPRESS_BASE_URL` | 快递 Agent 协议版本与基础地址 | `0.3` / `http://127.0.0.1:18111` |
| `MASTERCONTROL_MEETING_ROOM_PROTOCOL` / `MASTERCONTROL_MEETING_ROOM_BASE_URL` | 会议室 Agent 协议版本与基础地址 | `1.0` / `http://127.0.0.1:18121` |

## 对话页面

启动总控后打开 <http://127.0.0.1:18090/>（或你实际配置的端口），即可在浏览器里直接提问：

- 页面位于 `src/main/resources/static/index.html`，由 Spring Boot 静态资源直接提供，无需前端构建；
- 调用 `POST /api/graph/stream`，按智能体卡片实时展示 `reasoning` / `answer` 流式增量；
- 最终展示 `done` 事件里的完整回答，失败时展示 `error` 事件与 `runId`；
- 页面内置三个示例问题，Enter 发送、Shift+Enter 换行。

> 页面只展示效果，实际运行前仍需先启动三个远端 A2A Agent。

## 试一次连续委派

同步接口保持原有行为，返回最终结果：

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
data: {"agent":"order","channel":"reasoning","delta":"..."}

event: a2a.progress
data: {"agent":"order","channel":"answer","delta":"..."}

event: done
data: {"runId":"...","status":"COMPLETED","answer":"..."}

event: error
data: {"runId":"...","status":"FAILED","detail":"..."}
```

`a2a.progress` 的 `agent` 取 `order` / `express` / `meeting-room`，`channel` 取 `reasoning` / `answer`。工具只把完整 `answer` 文本交回主模型，思考增量只用于透传展示。

## 错误与数据依赖

- 远端失败、超时、协议版本不匹配或未返回正文时，`a2a_delegate` 返回受控中文提示，不把底层异常暴露给主模型。
- 未知登记名、缺少远端配置、不支持的协议版本同样返回受控提示。
- 验证数据依赖时，可以把订单号换成 2048，检查 `express` 收到的运单号是否跟着改变。也可直接问“运单 SF073921 到哪了”，观察模型能否跳过订单查询。实际调用顺序取决于模型，应用没有预设固定业务路线。

| 登记名 | task 参数 | 示例结果 |
| --- | --- | --- |
| `order` | 订单号 `1024` 或 `2048` | 分别返回运单号 `SF073921` 或 `YT006518` |
| `express` | 完整运单号 | 分别为正在派送或已到分拨中心 |
| `meeting-room` | 参会人数，如 `10` | 按容量筛选松厅（6 人）与竹厅（12 人），只查容量 |

## 代码入口

- [总控与模型指令](src/main/java/com/dzc/mastercontrol/config/OrchestratorConfig.java) 使用框架原生工具循环，注册日志与进度上下文拦截器。
- [工具调用日志拦截器](src/main/java/com/dzc/mastercontrol/interceptor/ToolCallLoggingInterceptor.java) 按 `runId` 记录工具名称、入参和返回结果。
- [进度上下文拦截器](src/main/java/com/dzc/mastercontrol/interceptor/A2aProgressContextInterceptor.java) 在工具执行期间暴露当前 `ExecutionContext`，供委派工具发布进度事件。
- [通用委派工具](src/main/java/com/dzc/mastercontrol/agent/A2aDelegateTool.java) 按登记名调用远端 A2A Agent，并上报进度。
- [远端客户端](src/main/java/com/dzc/mastercontrol/a2a/RemoteAgentRegistry.java) 按协议版本分发到 0.2.5 / 0.3 / 1.0 三个官方客户端适配。
- [接口测试](src/test/java/com/dzc/mastercontrol/controller/GraphControllerTest.java) 在本地模拟模型与远端，验证工具注册、连续委派、结果传递与 SSE 事件顺序。
- [协议分发测试](src/test/java/com/dzc/mastercontrol/a2a/RemoteAgentRegistryTest.java) 验证登记名到协议客户端与地址的分发及错误分支。

原七节点示例及暂停、恢复接口可在 Git 历史 `2381cbc` 中查看。
