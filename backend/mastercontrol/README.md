# Central Orchestrator V1 · 订单查询 POC

这个独立 Maven 工程使用 Java 21、Spring Boot 4.2.1、Spring MVC 7.1.1、Spring AI 2.1.1 和 Spring AI Agent 0.8.1。七个 Agent 都在本地运行，无需模型密钥、Nacos、A2A 或数据库。

## 启动

在 PowerShell 中进入本目录，确认 `mvn -version` 使用 JDK 21，然后运行以下命令。

```powershell
Set-Location D:\WorkSpace\Agentic\backend\mastercontrol
mvn -B test
mvn -B spring-boot:run
```

也可以用 `mvn -B package` 打包，再运行 `& "$env:JAVA_HOME\bin\java.exe" -jar target/mastercontrol-1.0-SNAPSHOT.jar`。服务默认仅监听本机 `127.0.0.1:18090`。按 Ctrl+C 停止。

## 执行与恢复

另开一个 PowerShell 窗口。PowerShell 的 POST 默认可能使用表单类型，以下示例显式指定 JSON。

```powershell
$base = "http://127.0.0.1:18090/api/graph"
$post = @{ Method = "Post"; ContentType = "application/json; charset=utf-8" }

# 完整执行 A 到 G
Invoke-RestMethod @post -Uri "$base/run"

# 单独开始一次新任务，等待三个查询都完成后，停在 F 前
$paused = Invoke-RestMethod @post -Uri "$base/pause"
$paused

# 只传 runId，继续执行 F 和 G
Invoke-RestMethod @post -Uri "$base/resume/$($paused.runId)"
```

`/run` 和 `/pause` 不带请求体时使用默认问题。也可以发送单行问题，演示仅包含星河商城 1024 号订单。

```powershell
$body = @{ question = "请帮我查星河商城 1024 号订单什么时候到？" } | ConvertTo-Json
Invoke-RestMethod @post -Uri "$base/run" -Body ([Text.Encoding]::UTF8.GetBytes($body))
```

| POST 接口 | 成功响应 | 失败情形 |
| --- | --- | --- |
| `/api/graph/run` | `COMPLETED`、runId 和答复 | 问题无效或无此订单返回 400 |
| `/api/graph/pause` | `PAUSED`、runId，answer 为 null | 查询失败就终止，不生成可恢复任务 |
| `/api/graph/resume/{runId}` | `COMPLETED`、原 runId 和答复 | ID 未知、重复恢复、重启后恢复均返回 404 |

正常执行和恢复的答复均为“你在小熊文具店买了蓝色书包，预计明天下午送达。”

## 读代码与看日志

从 [OrderGraph.java](src/main/java/com/dzc/mastercontrol/graph/OrderGraph.java) 开始。两个入口复用同一张图。`GraphAgent` 决定执行顺序，[七个 Mock Agent](src/main/java/com/dzc/mastercontrol/agent/) 只处理各自的输入。

```text
A 解析问题 → B 查订单 ┬─ C 商品 ID P42 → 蓝色书包   ─┐
                   ├─ D 店铺 ID S08 → 小熊文具店 ─┼→ F 汇总 → G 答复
                   └─ E 运单号 T77  → 明天下午   ─┘
```

- 过滤控制台中的同一 `runId`。C、D、E 分别模拟 300、200、100 ms 延迟。三个线程的执行时间应重叠，F 在最慢的分支结束后才开始。`SelectionPolicy.all()` 要求三路全部成功，按分支声明顺序组装结果。
- 暂停入口为顶层 Agent 启用 `CheckpointFeature`。框架在整个并行节点完成后保存结果，进入 F 前由 `AgentNodes.interrupt` 发出暂停信号。恢复时 `resumeResult` 只接收执行标识和继续信号，F 的输入由框架从快照还原。日志中应只新增 F 和 G 两个业务 Agent。
- [OrderGraphTest](src/test/java/com/dzc/mastercontrol/graph/OrderGraphTest.java) 用同步屏障验证三路真正并行，检查分支输入、汇总时机、恢复次数和失败处理。[GraphControllerTest](src/test/java/com/dzc/mastercontrol/controller/GraphControllerTest.java) 验证 MVC 接口。

**内存边界**　暂停任务保留在当前 JVM 中，直到恢复或进程退出，未设置过期时间。并发恢复同一任务时只有一个请求可以继续。失败直接终止，无重试。并行节点内部的单个分支没有独立检查点。
