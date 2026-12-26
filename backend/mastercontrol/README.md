# MasterControl · 动态委派示例

一次请求对应一次独立运行。总控使用 Spring AI Agent 0.8.1 的 `ModelGraphAgent` 和 `ToolCallLoop`。模型可以直接回复、追问，或反复调用唯一的工具 `a2a_delegate(agent, task)`。每次工具结果都会返回模型，由模型决定是否继续、如何传参。

## 启动

使用 JDK 21 和 Maven，在 `backend/mastercontrol` 目录执行。测试使用本地模拟模型，无需密钥。

```powershell
mvn -B clean verify
```

实际运行需要支持工具调用的 OpenAI 兼容模型。将本目录的 `.env.example` 复制为 `.env`，填写 `OPENAI_API_KEY`、`OPENAI_BASE_URL` 和 `OPENAI_MODEL`，或直接设置同名环境变量。地址填 API 根路径，如 `https://api.openai.com/v1`。不要提交密钥。

```powershell
mvn -B spring-boot:run
```

## 试一次连续委派

```powershell
$body = @{ question = "查一下订单 1024 的物流，再帮我看看 10 人能用哪个会议室。" } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:18090/api/graph/run" `
  -ContentType "application/json; charset=utf-8" -Body ([Text.Encoding]::UTF8.GetBytes($body))
```

响应包含 `runId`、`status` 和 `answer`。按 `runId` 查看控制台的工具入参和结果。日志会显示模拟查询内容，请使用演示数据。每次请求单独处理，若需要补充信息，请在下一次请求中写全问题。

| 模拟智能体 | task 参数 | 示例结果 |
| --- | --- | --- |
| `order` | 订单号 `1024` 或 `2048` | 分别返回运单号 `SF073921` 或 `YT006518` |
| `express` | 完整运单号 | 分别为正在派送或已到分拨中心 |
| `meeting-room` | 参会人数，如 `10` | 按容量筛选松厅（6 人）与竹厅（12 人），只查容量 |

验证数据依赖时，可以把订单号换成 2048，检查 `express` 收到的运单号是否跟着改变。也可直接问“运单 SF073921 到哪了”，观察模型能否跳过订单查询。实际调用顺序取决于模型，应用没有预设固定业务路线。

## 代码入口

- [总控与模型指令](src/main/java/com/dzc/mastercontrol/config/OrchestratorConfig.java) 使用框架原生工具循环，设置每次运行的图节点执行上限。
- [工具调用日志拦截器](src/main/java/com/dzc/mastercontrol/interceptor/ToolCallLoggingInterceptor.java) 按 `runId` 记录工具名称、入参和返回结果。
- [通用委派工具](src/main/java/com/dzc/mastercontrol/agent/A2aDelegateTool.java) 按登记名分发到三个进程内模拟服务，未连接 Nacos 或真实 A2A 网络。
- [接口测试](src/test/java/com/dzc/mastercontrol/controller/GraphControllerTest.java) 在本地模拟模型的 HTTP 响应，验证实际工具注册、执行和结果传递。真实模型的选路效果需要独立评估。

当前模块仅保留 `POST /api/graph/run`，请求体必须带非空 `question`。原七节点示例及暂停、恢复接口可在 Git 历史 `2381cbc` 中查看。
