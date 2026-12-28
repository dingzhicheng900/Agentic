# a2a-sdk-nacos 架构设计说明

> 本文档仅供人类阅读，用于理解 `a2a-sdk-nacos` 的定位、结构、运行时流程与设计取舍，不参与编译和运行，也不作为 AI 编程代理的上下文指令。工程接入步骤见上级目录的 [README.md](../README.md)。

## 1. 模块定位

`a2a-sdk-nacos` 是 `a2a-sdk` 中负责 **Nacos 3 AI Registry 适配** 的模块，收敛服务端「注册卡片与端点」和调用端「发现并读取远端智能体卡片」两类重复代码，供各业务模块以注解方式装配。

| 项目 | 约定 |
| --- | --- |
| Maven 坐标 | `com.dzc:a2a-sdk-nacos` |
| 包名 | `com.dzc.a2a.nacos` |
| 主要依赖 | `a2a-sdk-core`、`spring-boot-starter`、`nacos-client`、官方 A2A SDK（`a2a-java-sdk-client-transport-jsonrpc`） |
| 协议范围 | 只做 A2A 1.0.x；只支持 JSONRPC 绑定 |
| 配置前缀 | `a2a.nacos` |
| 环境变量契约 | 沿用各工程 `.env` 的 `NACOS_*`，由 `application.yml` 占位符映射为 kebab-case 配置键 |

模块不直接承载业务逻辑：业务模块提供一个或多个官方 `AgentCard` Bean，应用启动时全部卡片逐张注册；注入 `NacosAgentCatalog` 即可发现远端名单。

## 2. 模块边界与依赖关系

```
                     a2a-sdk-core
              （业务契约，本模块不直接实现其接口）
                      ▲
                      │
                 a2a-sdk-nacos
        ┌─────────────┼─────────────────┐
        │             │                 │
     config        registry          discovery
  客户端工厂/装配   卡片与端点注册     卡片发现目录
        │             │                 │
        └──────┬──────┴────────┬────────┘
               ▼               ▼
          nacos-client   官方 A2A SDK（AgentCard / JsonUtil）
```

- 依赖方向为 `core ← nacos`，与 `a2a-sdk-server` 互不依赖，可单独引入到只做发现的调用方（如 `webagent`）或只做注册的服务方（如 `expressagent`）；当前本模块代码未直接引用 `a2a-sdk-core` 的类型，仅按 SDK 模块层次声明依赖。
- `nacos-client` 通过 `AiFactory.createAiService(...)` 提供 `AiService`，其 `agent()` 子接口负责卡片与端点操作。
- 官方 A2A SDK 只用于两类场景：注册时把协议卡片序列化为 JSON 供 Nacos 模型反序列化；发现时把 Nacos 模型重新组装为官方 `AgentCard`。
- 本模块**不**依赖 `a2a-sdk-server`，因此不感知 JSON-RPC/SSE 服务端实现细节。

## 3. 包结构与职责

```
com.dzc.a2a.nacos
├── config/
│   ├── EnableNacosA2aRegistry.java     注册侧装配注解
│   ├── EnableNacosA2aDiscovery.java    发现侧装配注解
│   ├── NacosRegistryConfiguration.java 注册侧 Bean 装配
│   ├── NacosDiscoveryConfiguration.java 发现侧 Bean 装配
│   ├── NacosRegistryProperties.java    a2a.nacos.* 配置模型
│   └── NacosClientFactory.java         NacosRegistryProperties → AiService
├── registry/
│   ├── NacosRegistry.java              Spring 生命周期：启动注册、停机注销
│   ├── NacosAgentRegistrar.java        注册/注销与端点解析
│   └── NacosAgentCardConverter.java    协议卡片 → Nacos 卡片机械转换
└── discovery/
    └── NacosAgentCatalog.java          TTL 懒刷新目录、卡片过筛与转换
```

### 3.1 config 包

| 类型 | 职责 |
| --- | --- |
| `@EnableNacosA2aRegistry` | 通过 `@Import(NacosRegistryConfiguration.class)` 引入注册侧装配；业务模块需提供一个或多个 `AgentCard` Bean |
| `@EnableNacosA2aDiscovery` | 通过 `@Import(NacosDiscoveryConfiguration.class)` 引入发现侧装配，创建 `NacosAgentCatalog` |
| `NacosRegistryConfiguration` | 通过 `ObjectProvider<AgentCard>` 收集业务模块全部卡片（为空时抛 `IllegalStateException`），与 `NacosRegistryProperties` 一起构造 `NacosRegistry` |
| `NacosDiscoveryConfiguration` | 配置启用时创建带真实客户端的目录；未启用时创建 `aiService=null` 的禁用目录 |
| `NacosRegistryProperties` | 归一化配置值：`grpcPortOffset` 默认 `1000`、`username` 默认 `nacos`，其余去空白；`enabled()` 以 `serverAddr` 非空为准 |
| `NacosClientFactory` | 无状态工具类：把配置翻译为 `Properties` 并调用 `AiFactory.createAiService`，仅在有值时设置 namespace / password |

两个 `@Enable*` 注解彼此独立，注册方与发现方按需引入，不强制同时启用。

### 3.2 registry 包

**NacosRegistry**（生命周期入口）

- 实现 `ApplicationRunner`：应用启动完成后执行注册。
- 支持同一应用注册多张卡片：构造时接收 `List<AgentCard>`（装配层已收集全部 `AgentCard` Bean 并保证非空），启动逐张注册、停机逐张注销。
- 构造时若 `properties.enabled()` 为 false，则不创建 Nacos 客户端、也不构造 `NacosAgentRegistrar`，`registrar` 保持 null，`run()` 只记录跳过日志，保持本地直连模式。
- `@PreDestroy` 触发 `deregisterAndClose()`，优雅停机时先逐张注销端点再关闭客户端。
- 只负责 Spring 生命周期开关，具体客户端创建、卡片转换、注册/注销分别委托给 `NacosClientFactory` 与 `NacosAgentRegistrar`。

**NacosAgentRegistrar**（注册执行者）

- 构造时校验卡片列表非空、卡片不为 null、`name + version` 不重复（违规抛 `IllegalArgumentException`），并从每张 `AgentCard` 推导端点信息 `Endpoint(protocolBinding, host, port, path)`，组成按顺序保存的 `RegisteredAgent(card, endpoint)` 列表。
- `register(namespace)`：逐张卡片执行
  1. 将协议卡片转换为 Nacos 模型卡片并 `releaseAgentCard(..., "SERVICE", true)`；
  2. 以卡片名与版本 `registerAgentEndpoint(name, version, host, port, protocolBinding, path, false)`。
- `deregisterAndClose()`：逐张 `deregisterAgentEndpoint`，最后在 `finally` 中 `aiService.shutdown()`。
- 单张卡片注册失败只记 error 日志、不抛出，不影响其余卡片与应用启动；注销失败只记 warn，依赖心跳超时让 Nacos 自动判下线。
- 端点解析规则（`resolveEndpoint`）：
  - 取卡片 `supportedInterfaces` 的第一个（首选）接口；
  - 协议绑定直接沿用卡片声明；
  - 主机、端口、路径取自接口 URL；URL 缺端口时按 scheme 补默认值（http→80，https→443），缺路径或路径为空白时回退 `/a2a`；
  - URL 缺少 scheme 或 host 时抛 `IllegalStateException`，属于配置错误而非可忽略的注册失败。
- 注册类型固定为 `SERVICE`：只有 `SERVICE` 具备心跳在线语义，对端下线后能被发现方自动过滤。

**NacosAgentCardConverter**（卡片转换工具）

- `toNacosCard(AgentCard)`：先把官方协议卡片用官方 `JsonUtil` 序列化成 JSON（与 `/.well-known/agent-card.json` 输出的结构同源），再用 Nacos 的 `JsonUtils.toObj` 反序列化为 Nacos 模型卡片。
- 顶层 `protocolVersion` 取 `supportedInterfaces` 首个接口的协议版本，保持与接口声明一致。
- 设计目的：不手写第二套字段映射，以后修改卡片只需改业务模块的 `AgentCard` Bean。

### 3.3 discovery 包

**NacosAgentCatalog**（发现目录）

- 同时是 Spring 的 `ApplicationRunner`：应用启动后预热一次名单，失败仅告警，首次读取时会重试。
- 状态模型：
  - `aiService`：为 null 表示未配置 Nacos，`isEnabled()` 返回 false，`snapshot()` 恒为空表；
  - `snapshot`：最近一次成功刷新的过筛结果，`Map<agentName, AgentCard>`（不可变）；
  - `lastRefreshAt`：最近一次成功刷新时间，与 `CACHE_TTL`（5 分钟）共同判断是否过期。
- `snapshot()` 行为（`synchronized` 保证并发刷新串行）：
  1. 未启用 → 返回空表；
  2. 尚未成功加载过 → 同步 `refresh()`，失败向上抛出；
  3. 已过期 → 尝试 `refresh()`，失败捕获 `A2aCatalogException` 后沿用旧快照；
  4. 未过期 → 直接返回缓存快照。
- `refresh()` 全量流程：
  1. 通过 `aiService.agent().searchAgents(request)` 分页搜索（`protocolsAny=["a2a"]`，`pageSize=100`）；
  2. 对每条 `AgentSummary` 调用 `getAgentCard(agentName)` 读取详情；`NacosException.NOT_FOUND` 视为该 Agent 无可用 A2A 卡片，跳过；
  3. 经 `filterSupportedCard` 过筛并转换为官方 `AgentCard`；
  4. 所有分页成功后一次性替换 `snapshot` 与 `lastRefreshAt`，中途失败不会破坏旧快照。
- `filterSupportedCard(info)` 过筛规则（纯函数，可直接单测）：
  - `supportedInterfaces` 为空 → 整只跳过；
  - 保留同时满足以下条件的接口：
    - `protocolBinding` 忽略大小写等于 `JSONRPC`；
    - `protocolVersion` 匹配 `1\.0(?:\.\d+)?`（1.0 或 1.0.x）；
    - `url` 通过 `allowedOutboundUrl` 出站白名单；
  - 没有任何合格接口 → 整只跳过；
  - 保留的接口中，`tenant` 取首个非空值，其余保留在各自 `AgentInterface`；
  - 组装官方 `AgentCard`：名称/描述/版本/输入输出模式缺失时补空串或空列表，能力位（streaming / pushNotifications / extendedAgentCard）由 Nacos 能力模型映射，技能列表过滤 null 后逐项映射。
- `allowedOutboundUrl(url)` 出站地址白名单：
  - 必须能解析为带 host 的 URI，且不允许携带 userInfo、query、fragment；
  - `https` 允许任意主机；
  - `http` 只允许回环地址：`127.0.0.1`、`localhost`、`::1`（URI 主机形式 `[::1]` 也接受）；
  - 其他 scheme 或解析失败一律拒绝。
- `close()`：容器关闭时释放 Nacos 客户端；未启用模式无事可做。

## 4. 配置模型

`NacosRegistryProperties` 绑定前缀 `a2a.nacos`，与 `NACOS_*` 环境变量的典型映射如下：

| 配置键 | 环境变量 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `a2a.nacos.server-addr` | `NACOS_SERVER_ADDR` | 空 | 留空 = 不启用注册/发现，保持本地直连模式 |
| `a2a.nacos.grpc-port-offset` | `NACOS_GRPC_PORT_OFFSET` | `1000` | Nacos gRPC 端口偏移 |
| `a2a.nacos.namespace` | `NACOS_NAMESPACE` | 空（public） | 命名空间 |
| `a2a.nacos.username` | `NACOS_USERNAME` | `nacos` | 用户名 |
| `a2a.nacos.password` | `NACOS_PASSWORD` | 空 | 密码；为空时不给客户端设置该属性 |

## 5. 运行时流程

### 5.1 服务端注册

```
Spring 启动完成（ApplicationRunner）
  └─ NacosRegistry.run
       ├─ 未配置 serverAddr → 记录日志并跳过
       └─ NacosAgentRegistrar.register（逐张卡片循环）
            ├─ NacosAgentCardConverter.toNacosCard(AgentCard)
            │     └─ 官方 JsonUtil 序列化 → Nacos JsonUtils 反序列化
            ├─ aiService.agent().releaseAgentCard(card, "SERVICE", true)
            └─ aiService.agent().registerAgentEndpoint(name, version, host, port, binding, path, false)
                 └─ 单张失败只记 error 日志，不影响其余卡片与本地端点

Spring 关闭（@PreDestroy）
  └─ NacosRegistry.shutdown
       └─ NacosAgentRegistrar.deregisterAndClose
            ├─ 逐张 deregisterAgentEndpoint(...)（失败记 warn）
            └─ aiService.shutdown()（在 finally 中执行）
```

### 5.2 调用端发现

```
Spring 启动完成（ApplicationRunner）
  └─ NacosAgentCatalog.run（预热一次，失败仅告警）

业务调用 snapshot()
  ├─ aiService == null → 返回空表
  ├─ 未加载过 → refresh()（失败抛出）
  ├─ 已过期（> 5 分钟）→ refresh()（失败沿用旧快照并告警）
  └─ 未过期 → 返回缓存
        refresh()
          ├─ searchAgents(protocolsAny=a2a, pageSize=100) 分页
          ├─ 每个 Agent：getAgentCard(name)
          │     ├─ NOT_FOUND → 跳过
          │     └─ filterSupportedCard → 无合格接口则跳过
          └─ 全部成功 → 原子替换 snapshot 与 lastRefreshAt
```

## 6. 错误处理与降级策略

| 场景 | 处理 |
| --- | --- |
| 注册侧没有任何 `AgentCard` Bean | `NacosRegistryConfiguration` 抛 `IllegalStateException`，启动失败 |
| 卡片列表为空 / 含 null / `name + version` 重复 | `NacosAgentRegistrar` 构造时抛 `IllegalArgumentException`，启动失败 |
| 卡片接口地址缺少主机或协议、格式非法 | `resolveEndpoint` 抛 `IllegalStateException`，启动失败 |
| 创建 Nacos 客户端失败（`NacosException`） | `NacosClientFactory` 包成 `IllegalStateException` 抛出，属启动期配置错误 |
| 启动注册失败 | 单张记录 error，不阻断启动与其他卡片；本地卡片端点照常服务，调用方下一轮刷新会看不到它 |
| 停机注销失败 | 单张记录 warn，其余卡片继续注销；客户端仍在 `finally` 中关闭；端点随心跳超时自动下线 |
| 启动预热发现失败 | 记录 warn，首次委派读取时重试 |
| 发现刷新失败 | 记录 warn，沿用旧快照；未成功加载过时向上抛出 `A2aCatalogException` |
| 单个 Agent 读卡 `NOT_FOUND` | 记录 debug 并跳过该 Agent，不影响其他 Agent |
| 单个 Agent 卡片不合格 | 记录 warn 并跳过该 Agent |
| 未配置 `NACOS_SERVER_ADDR` | 注册侧跳过、发现侧 `isEnabled()` 为 false 且 `snapshot()` 恒为空表 |

## 7. 设计取舍与演进边界

### 已做的取舍

1. **注册与发现拆成两个独立装配入口**：服务方通常只需 `@EnableNacosA2aRegistry`，调用方只需 `@EnableNacosA2aDiscovery`，避免引入无关 Bean 与客户端连接。
2. **一应用多卡片逐张注册**：注册侧收集应用内全部 `AgentCard` Bean，按 `name + version` 去重后逐张注册与注销；单张失败不影响其余卡片。发现侧以 Nacos 登记名为 key，多张卡片在目录中表现为多个独立智能体。
3. **卡片转换走 JSON 机械映射**：不手写 Nacos 模型与官方 `AgentCard` 之间的字段对应，降低官方协议升级或卡片字段变更时的维护成本。
4. **端点与卡片同源**：注册端点从 `AgentCard.supportedInterfaces` 的首选接口推导，保证 `/.well-known/agent-card.json` 公布的地址与 Nacos 登记端点一致。
5. **注册失败不阻断启动**：本机演示与本地直连模式优先，Nacos 不可用时服务仍能启动；发现侧同理，启动预热失败可重试。
6. **发现目录内置过筛与出站白名单**：只暴露「当前能调用的」1.0 JSONRPC 智能体；拒绝非 https 且非回环的 http 地址，也拒绝携带用户信息、查询串、片段的 URL，降低调用端误连风险。
7. **仅 Nacos 动态发现，无静态兜底**：本模块只提供 Nacos 目录能力，静态名单或兜底策略不在本模块实现，由业务模块自行决定。
8. **TTL 懒刷新而非定时轮询**：5 分钟缓存 + 读取时过期判断，无额外调度线程；刷新失败保留旧快照，保证可用性。
9. **状态不可变替换**：快照构建完成后再原子替换，避免读到半成品名单。

### 什么该放进本模块，什么不该

| 放进本模块 | 不放进本模块 |
| --- | --- |
| Nacos 客户端创建、配置归一化与 `@Enable*` 装配 | 业务 Agent 的卡片内容、技能定义与提示词 |
| 卡片/端点注册、注销与端点推导 | A2A JSON-RPC/SSE 服务端实现（属于 `a2a-sdk-server`） |
| 远端卡片拉取、过筛、缓存与降级 | 调用远端智能体的 HTTP 传输、重试与编排逻辑 |
| 协议卡片与 Nacos 模型之间的转换 | 业务级的静态 Agent 名单与路由策略 |

## 8. 文件清单

| 文件 | 职责 |
| --- | --- |
| `config/EnableNacosA2aRegistry.java` | 注册侧装配注解，导入 `NacosRegistryConfiguration` |
| `config/EnableNacosA2aDiscovery.java` | 发现侧装配注解，导入 `NacosDiscoveryConfiguration` |
| `config/NacosRegistryConfiguration.java` | 收集全部 `AgentCard` Bean（非空校验）与配置装配 `NacosRegistry` |
| `config/NacosDiscoveryConfiguration.java` | 装配启用或禁用模式的 `NacosAgentCatalog` |
| `config/NacosRegistryProperties.java` | `a2a.nacos.*` 配置记录与归一化 |
| `config/NacosClientFactory.java` | 无状态工厂，把配置转为 `AiService` |
| `registry/NacosRegistry.java` | Spring 生命周期：启动注册、停机注销、禁用模式跳过 |
| `registry/NacosAgentRegistrar.java` | 多卡片校验（非空/非 null/`name+version` 去重）、逐张注册注销、首选接口端点推导 |
| `registry/NacosAgentCardConverter.java` | 官方协议卡片 → Nacos 模型卡片 |
| `discovery/NacosAgentCatalog.java` | TTL 懒刷新目录、分页拉取、卡片过筛、出站地址白名单 |
| `src/test/java/.../NacosAgentRegistrarTest.java` | 端点解析规则、多卡片注册/注销与重名校验单测 |
