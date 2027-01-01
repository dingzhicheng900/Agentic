# expressagent —— 快递小助

快递小助通过 Spring AI 2.1.0 提供 A2A 1.0 服务，供 `webagent` 查询快递轨迹。查询 PostgreSQL 中的演示数据，询问「SF1234567890 到哪了？」时，会返回承运方、当前状态和最近节点。

以下 Maven 命令在 `backend/agent` 目录运行。参见 [A2A 协议设计与验证](../webagent/docs/specs/2026-12-22-a2a-1.0-design.md)。

## 定位

- 总控是 `webagent` 的 AgentScope 主助手：注册通用委派工具 `a2a_delegate({agent, task})`，远端名单来自 Nacos AI Registry，经官方 SDK 客户端（`a2a-java-sdk-client-transport-jsonrpc:1.5.1.Final`）发 A2A 1.0 JSON-RPC `SendMessage`。
- `webagent` 的 `a2a_delegate` 会读取卡片能力。卡片 `capabilities.streaming=true` 时都改走 `SendStreamingMessage` 并消费 SSE（webagent 把远端思考/正文增量实时挂到 `a2a_delegate` 工具行下，最终仍只把完整回答交给主模型）；`streaming=false` 的卡片继续走阻塞 `SendMessage`，两条路径都由本模块支持。
- 本模块是**另一个框架**（Spring AI，不是 AgentScope）的服务端，故意换框架来证明 A2A 1.0 的互操作性。
- 独立工程：继承 `backend/agent/pom.xml`（JDK 21 + Boot 4.2.0），但**不在根 Reactor 的 modules 里**，单独用 `-f expressagent/pom.xml` 构建。

```
浏览器 (5173)
   │ AG-UI SSE
webagent 主助手 (18080)            ← 总控（AgentScope Harness）
   │ a2a_delegate 委派工具 · A2A-Version: 1.0 · method=SendMessage
   │        ↑ 名单来自 Nacos（public 命名空间）
快递小助 (18083)                   ← 本模块（Spring AI 2.1.0）
   ├ 启动时向 Nacos 注册卡片与心跳端点（SERVICE 类型，下线自动消失）
   ├ GET /agents/express-agent/.well-known/agent-card.json   ← 卡片：1.0 + JSONRPC，streaming=true
   ├ POST /agents/express-agent/a2a                          ← JSONRPCHandler：SendMessage 返回 JSON，SendStreamingMessage 返回 SSE
   └ ChatClient（LLM 循环）→ @Tool queryTrajectory → MyBatis-Flex → PostgreSQL（express_* 三张表）
```

## 运行

Spring Boot 通过 `spring.config.import` 按 properties 格式读取工作目录的 `.env`。下面的 Maven 启动命令已将工作目录设为 `backend/agent`，与 WebAgent 共用同一份文件。用 IDE 直接运行时，将工作目录设为 `backend/agent`，或用 JVM 参数 `-Dexpressagent.env-dir=D:/WorkSpace/Agentic/backend/agent` 指定目录。

`.env` 可省略，系统环境变量优先于文件。请提供 `OPENAI_API_KEY`，按需设置 `OPENAI_BASE_URL`（保留 `/v1` 或 `/v4` 等版本路径）和 `OPENAI_MODEL`。文件中使用 `KEY=value`，不要给值加引号，注释单独占一行。

数据库使用 `EXPRESSAGENT_DB_*` 环境变量（未设置时回退到共享 `.env` 里的 `WEBAGENT_DB_*`，默认连接本机 `localhost:5432/agent`，用户名 `postgres`），与 webagent 共用同一个 PostgreSQL 实例和库，表用 `express_` 前缀隔离。启动时执行 `src/main/resources/schema.sql`（`spring.sql.init.mode=always`），建表、注释和种子数据均幂等。

A2A 1.0 服务端装配与 Nacos 注册已抽到同工程的 `a2a-sdk` 公共模块（`a2a-sdk-core` / `a2a-sdk-server` / `a2a-sdk-nacos`），本模块只保留 Spring AI 业务层。expressagent 独立于根 Reactor 构建，首次或修改 SDK 后先安装父 POM 与 SDK：

```bash
# 在 backend/agent 目录执行：安装父 POM 与 a2a-sdk 到本地仓库
mvn -B -N install
mvn -B -f a2a-sdk/pom.xml install

# 启动（http://127.0.0.1:18083）
mvn -B spring-boot:run -f expressagent/pom.xml -Dspring-boot.run.jvmArguments="-Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8"

# 测试（不连网：假模型走真实 @Tool 循环 + SDK 客户端回环 + 卡片契约）
mvn -B -f expressagent/pom.xml test
```

### 卡片契约验证

默认测试已覆盖：协议卡片通过官方 SDK 校验与 golden 快照（`src/test/resources/contracts/express-agent-card.json`），Nacos 模型由同一张卡片机械转换后核心字段一致、并通过官方 Nacos 校验器与归一化检查。

真实 Nacos 闭环（官方客户端从 Nacos 读回卡片并驱动 `SendMessage`）默认跳过，需要本机 Nacos 3.3.1 与独立命名空间（避免污染 `public` 名单）：

```bash
# 一次性创建测试命名空间
TOKEN=$(curl -s -X POST http://127.0.0.1:8848/nacos/v1/auth/login -d "username=nacos&password=nacos" | sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p')
curl -s -X POST -H "accessToken: $TOKEN" "http://127.0.0.1:8848/nacos/v3/admin/core/namespace" \
  -d "namespaceId=expressagent-it&namespaceName=expressagent-it&namespaceDesc=expressagent contract test"

# 运行真实 Nacos 闭环（随机 agent 名，写入仅限 expressagent-it 命名空间）
mvn -B -f expressagent/pom.xml test \
  -Dtest='A2aEndpointTest#nacosStoredCardDrivesOfficialSdkClient' \
  -Dexpressagent.nacos.it=true
```

webagent 真实总控联调（需 18080 空闲、Nacos 与模型配置就绪）：启动 expressagent（把 `express-agent` 注册到 `public`）→ 启动 webagent → 发送「SF1234567890 到哪了？」→ 确认总控经 `a2a_delegate` 选中 `express-agent` 并返回轨迹播报。

webagent 侧的对接开关在 `backend/agent/.env`：

```bash
# 留空时 webagent 不注册 a2a_delegate，本模块不做 Nacos 注册
NACOS_SERVER_ADDR=127.0.0.1:8848
# 留空使用 public 默认命名空间，两端共用同一组 NACOS_*
NACOS_NAMESPACE=
```

配置了 `NACOS_SERVER_ADDR` 时，本模块启动即通过 `a2a-sdk-nacos` 向 Nacos 注册：`releaseAgentCard(card, "SERVICE", true)` + `registerAgentEndpoint`。本模块只暴露一张卡片——`ExpressAgentConfig.expressAgentCard` 定义的协议卡片；`a2a-sdk` 本身支持同应用多卡片（每个卡片配一个 `A2aAgent` Bean，按 `/agents/{卡片名}` 路由，Nacos 逐张注册）。Nacos 模型由 `NacosAgentCardConverter` 序列化成 A2A 1.0 JSON 后机械转换，不再手写第二份内容。**登记名必须是 ASCII**（Nacos 校验 agentName，中文会被拒），直接取卡片 `name`（`express-agent`），卡片与登记名天然一致；登记端点的协议绑定、主机、端口与路径也从卡片 `supportedInterfaces` 的首个接口推导，不在配置里另设一份。Nacos 相关类分工（均在 `a2a-sdk-nacos`）：`NacosClientFactory` 建客户端、`NacosAgentCardConverter` 转卡片、`NacosAgentRegistrar` 注册/注销端点、`NacosRegistry` 只管启动与停机生命周期。停机先注销端点再关客户端（关闭失败只记 warn），注册失败只记错误不阻断启动（本地卡片端点照常服务）。webagent 侧按 TTL 拉名单，`agent` 参数取 `express-agent`。委派链路的设计见 `backend/agent/webagent/docs/specs/2026-12-22-a2a-delegate-tool-design.md`。

## 关键装配（踩过的坑）

1. **JSONRPC 传输要自己声明可用**：`AgentCardValidator` 用 `ServiceLoader` 找 `TransportMetadata` 实现，官方服务端 jar 没带 JSONRPC 的实现——`a2a-sdk-server` 的 `JsonRpcTransportMetadata` + `META-INF/services/` 注册补上，否则请求一律 InternalError。
2. **`ServerCallContext` 必须带请求协议版本**：不带时 SDK 默认按 `0.3` 校验，1.0 卡片直接被拒。`a2a-sdk-server` 的 `A2aController` 从 `A2A-Version` 请求头取值传入。
3. **授权默认 fail-closed**：SDK 自带的 `META-INF/a2a-defaults.properties` 写死 `a2a.authorization.required=true`，没配 `TaskAuthorizationProvider` 时一切操作抛 `TaskNotFoundError`。本机匿名演示用 `a2a-sdk-server` 的 `A2aConfigProvider` 显式改 fail-open（该类用自己的 ClassLoader 读同一份默认配置，不依赖线程上下文类加载器——surefire 下 CCL 是裸 AppClassLoader，SDK 自带的按 CCL 扫描会拿到空配置）。
4. **SDK 序列化用 Gson**：控制器直接拿原始报文字符串走 `JsonUtil.fromJson/toJson`，不混 Jackson。JSON-RPC `id` 只接受 null / String / Number。
5. **Spring AI 侧**：`ChatClient.Builder.defaultTools(expressTools)` 挂 `@Tool`，人设用 `defaultSystem` 收敛输出（只播报、不编造、查不到明说）；编译需要 `-parameters`（`@Tool` 入参 schema 依赖参数名，父 POM 没统一开）。
6. **事件总线**：`InMemoryTaskStore + MainEventBus + MainEventBusProcessor + DefaultRequestHandler.builder()` 一条线装配，构造器会自启动事件总线；执行器里 `startWork → addArtifact → complete` 走完整任务路径，非流式 `SendMessage` 返回完成的 Task，流式 `SendStreamingMessage` 逐事件写 SSE。
7. **流式与阻塞共用执行器，靠 Context 标记区分**：SDK 的 `RequestContext` 没有流式标志位，`A2aController` 在 `ServerCallContext.state` 放入 `a2a.streaming`，`A2aExecutor` 据此选择业务 Handler 的 `answer()`（单段 artifact）或 `stream()`（逐块 artifact）。阻塞路径不拆块，是因为现有阻塞客户端拼接多个 `TextPart` 时按换行分隔。
8. **流式双通道 artifact**：流式路径从 `ChatResponse` 的 `AssistantMessage` 零件里分别取 `ReasoningPart` 与正文，思考走 `metadata={"channel":"reasoning"}`，回答走 `metadata={"channel":"answer"}`，两个通道各自固定 `artifactId`；首块 `append=false`、后续 `append=true`。Spring AI 2.1.0 的 OpenAI 客户端会把模型的 `reasoning_content` 解析成 `ReasoningPart`；如果当前模型不返回它，思考通道为空，只流正文。对不存在的 artifact 传 `append=true` 会被 SDK 直接丢弃。流式中间件用 SDK 的 `SseFormatter` 生成 `data + id` 帧、`HttpServletResponse` 写 `text/event-stream`；客户端断连时 Controller 取消订阅并调 `ServerCallContext.invokeEventConsumerCancelCallback()`。
9. **流式工具调用由 Spring AI 的 `ToolCallingAdvisor` 接管**：`chatModel.getOptions()` 必须是 `ToolCallingChatOptions`，否则流式请求不会被工具 advisor 接管（测试里的 mock 也要这样返回）。

## 数据源与种子数据

`expressagent` 通过 MyBatis-Flex 读取 PostgreSQL 三张表：`express_carriers`（承运商字典）、`express_waybills`（运单主表，冗余当前状态）、`express_tracking_events`（轨迹节点，按 `seq` 升序）。建表、列注释与种子数据都在 `src/main/resources/schema.sql`，每次启动幂等执行：4 家承运商（sf / yto / jd / zto）、4 个固定单号（顺丰已签收、圆通派送中、京东运输中、中通已揽收）共 11 个轨迹节点。查无此单返回固定话术，不编造。

## 测试覆盖

- `A2aEndpointTest`：假模型（`ToolCallingManager` 真实执行 `@Tool`，阻塞与流式两条工具循环；流式额外产出 reasoning/answer 两种分块；轨迹服务用测试替身）+ 随机端口——卡片 1.0/JSONRPC/streaming 声明、SDK 客户端阻塞回环拿到 COMPLETED 任务、SDK 客户端流式回环按 `metadata.channel` 区分思考与回答并拼出增量 artifact、裸 JSON-RPC 信封 id 回显、裸 SSE 帧格式与分块 append 语义、流式非法参数与协议版本的 SSE 错误事件、未知方法 -32601、坏报文 -32700；`nacosStoredCardDrivesOfficialSdkClient`（默认跳过）走真实 Nacos 注册/读回并驱动官方客户端完成 SendMessage。
- `AgentCardContractTest`：协议卡片官方 SDK 校验 + golden 快照；Nacos 模型与协议卡片核心字段语义一致、通过 Nacos 官方校验器与归一化检查。
- SDK 侧 `a2a-sdk-server` 的 `A2aAgentRegistryTest` / `A2aControllerTest`：多卡片按卡片名路由、未知 Agent 404、卡片名重复/非法校验；`a2a-sdk-nacos` 的 `NacosAgentRegistrarTest`：登记端点从卡片 `supportedInterfaces` 首个接口推导（协议绑定、显式/默认端口、缺省路径）以及多卡片注册/注销与重名校验。
- `TrajectoryServiceTest`：播报格式、单号归一化、查无此单话术（mapper 用 `TrajectoryFixture` mock，种子数据与 `schema.sql` 一致）。
- `A2aEndpointTest` 用 `@MockitoBean` 替换 `TrajectoryService` 并把查询委托给 `TrajectoryFixture`，测试不连数据库；`spring.sql.init.mode=never` 关闭启动建表。

## 明确不做（首版）

多轮 `contextId` 续接、认证、`GetTask` / `CancelTask`、外部快递公司 API 接入（当前轨迹数据来自本地 PostgreSQL 种子数据）。扩展方式见设计文档第 4 节。
