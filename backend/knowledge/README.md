# 聚餐选店知识库

独立 Maven 模块，使用 Java 21、Spring Boot 4.2.1、Spring AI 2.1.1 和 spring-ai-agent 0.8.1。业务库保存可核对的事实，向量库用来比较主观偏好。数据全部虚构，无法预订或查询实时余位。

## 在本机启动

在 `backend/knowledge` 目录使用 PowerShell 7、JDK 21、Maven 和 Docker Compose。第一次构建数据库镜像需要从 Alpine 仓库安装 PostgreSQL 18、PostGIS、contrib 和 pgvector。

1. 执行 `Copy-Item .env.example .env`，填写两个数据库密码、OpenAI 兼容网关的地址、密钥和支持工具调用的对话模型。地址含 `/v1`。网关需要支持 `enable_thinking=false`。启动时从当前目录读取本地配置。
2. 向量接口与对话接口分开时，同时填写 `EMBEDDING_BASE_URL` 和 `EMBEDDING_API_KEY`。未设置时两项分别沿用对话网关配置。填写向量模型及实际维度，例如 BGE 中文小模型配 512 维。只提供对话接口时仍可筛选和回查，偏好检索失败会明确说明。
3. 运行以下命令。**重建会清空本模块 Compose 业务库的八张表和向量表**，仅用于模拟数据。两个容器使用各自的数据卷，初次初始化后修改密码需要同步修改数据库账户。

```powershell
./rebuild.ps1
mvn -B -ntp package
& "$env:JAVA_HOME/bin/java.exe" -jar target/knowledge-1.0-SNAPSHOT.jar
```

另开一个终端，在相同目录补齐空间信息并建索引。仅使用 SQL 的问题可直接查询。默认业务库和向量库分别映射到本机 15432 和 15433，应用监听 127.0.0.1 的 18120 端口。管理接口没有认证，只用于本地学习。

```powershell
$base = 'http://127.0.0.1:18120'
Invoke-RestMethod "$base/actuator/health"
Invoke-RestMethod "$base/api/admin/spatial" -Method Post
foreach ($c in '粤菜','川菜','火锅','日料') {
    Invoke-RestMethod "$base/api/admin/vectorize?cuisine=$c" -Method Post
}
$q = [uri]::EscapeDataString('周五晚上7点六个人在人民广场商圈吃粤菜，人均100以内，要包间和停车，最好安静')
Invoke-RestMethod "$base/api/admin/decompose?q=$q" | ConvertTo-Json -Depth 6
Invoke-RestMethod "$base/api/qa?query=$q"
Invoke-RestMethod "$base/api/restaurant/101"
./verify-chat.ps1
```

停止应用后运行 `docker compose down` 保留数据。修改镜像构建文件时先执行 `docker compose build`。已有外部库可手工依次执行 `schema.sql` 与 `hours.sql`，另在空白演示库执行 `seed.sql`。更换向量维度时需单独重建向量表并全量入库。

## 请求与返回

| 路径 | 说明 |
| --- | --- |
| POST `/api/admin/vectorize?cuisine=粤菜` | 按 ID 分页，每批最多 8 店，返回 processed。重复请求按稳定 UUID 更新 |
| POST `/api/admin/spatial` | 仅补空地理点，返回 updated。先用库中成对的坐标，再找地址或 metadata 中的经纬度对 |
| GET `/api/admin/decompose?q=问题` | 原问题、条件、任务、上海时间、待澄清项、向量偏好与带命名参数的 SQL |
| GET `/api/qa?query=问题` | 单轮。answer 为核实后的中文回答，candidates 是完整合格 ID，sources 是展示顺序。详情指代只返回对应来源 |
| GET `/api/restaurant/101` | 分店资料和摘要，未提供的结构化字段用 null 或空列表，删除或不存在返回 404 |
| POST `/api/agent/chat` | JSON 请求体 `{"message":"人均可以到 120","conversationId":"dinner-1"}`，返回格式同单轮 |

缺起点时用同一会话补充 `(121.47,31.23)`。无法解析、校验失败或超过 500 家返回 400，数据库或模型调用异常返回 503。计数不把门店逐一列为来源。涉及原始问题的 URL 和拆解响应可能含精确坐标，不应开启请求正文或访问参数日志。

## 设计与取舍

- **筛选**。模型按 [提示词](src/main/resources/prompts/restaurant-query-plan.st) 输出 JSON 条件变更。服务合并上轮条件，校验关键字段，按允许的字段编译只读 SQL。拒绝原始 SQL 字段。工具只能提交与当前编译结果逐字相同的 SQL，绑定值与语句分离。业务事务只读，语句超时 5 秒，结果多取一条检测截断。地理筛选使用 PostGIS 的 geography，距离单位为米。时段采用 [regular_open](src/main/resources/sql/hours.sql) 的三值判断。
- **证据**。关联表按店分别聚合，设施的存在和包间低消、容量分两步检查。近似候选通过一次投影找出恰好一项条件未通过的门店，保持经营状态与删除限制。评价只支持偏好，均分与评价数从整组评价计算。预算只改上限时会从全库重新查询。
- **混合问答**。单轮使用终止型 RestaurantRagAdvisor。搜索先查完整候选，再查语义前十，只有描述与当前门店一致的命中才可参与比较。主观证据按本店近期评价、介绍判定正负，正面证据之间使用相似度辅助排序，其余按距离、ID 处理。模型调用期间不占用业务事务，返回前再取一致快照。统计及指定评分排名走完整集合。
- **Agent**。ChatClientAgent 只挂通用日志 Advisor，三个工具共享本轮已验证计划。工具直接返回结构化结果。若模型跳过工具并返回了可解析对象，服务丢弃其文本，按已验证计划调用工具。分店序号按上次展示列表解析，再回查当前状态。会话按 ID 串行处理，仅保存于单进程内存，重启丢失，没有分布式会话或过期回收。
- **边界**。容量和低消只识别常见附注写法，聊天环境评价用有限的正负表达和原文匹配，复杂否定、冲突和未见过的偏好仍需人工确认。行政节假日、排队、预订、真实收费和路程耗时无法推断。没有启用可选 MCP 或 ModelGraphAgent。

## 验收

```powershell
mvn -B -ntp test
# 仅对上述已初始化的模拟库启用集成测试，变更在事务内回滚
$env:KNOWLEDGE_IT='true'
mvn -B -ntp package
Remove-Item Env:KNOWLEDGE_IT
# 需要已启动的应用与真实对话模型
./verify-chat.ps1
```

默认单测不访问网络。集成测试使用固定条件、真实 PostgreSQL 与模拟向量命中，HTTP 脚本会实际请求对话模型。参见[需求与固定样例](docs/requirements.md)、[验证记录](docs/验证记录.md)和[面试复盘](docs/面试复盘与场景迁移.md)。
