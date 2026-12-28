# a2a-sdk —— A2A 与 Nacos 公共基座

`backend/agent` 工程内的公共模块，收敛 A2A 1.0 服务端协议装配与 Nacos 3 AI Registry 注册/发现的模板代码。业务模块只保留协议卡片（官方 `AgentCard`）与 Agent 业务实现。

## 模块

```
a2a-sdk
├── a2a-sdk-core      最小业务契约：AgentStreamHandler、AgentChunk、AgentException（无 Spring / Nacos / 官方 SDK）
├── a2a-sdk-server    A2A 1.0 服务端装配：JSON-RPC/SSE 控制器、执行器、配置提供方
└── a2a-sdk-nacos     Nacos 3 适配：客户端工厂、卡片/端点注册、TTL 发现目录（依赖官方 A2A SDK 做卡片转换与发现）
```

依赖方向：`core ← server`、`core ← nacos`；`server` 与 `nacos` 互不依赖，可单独引入。

## 新 Agent 接入

一个应用可以同时暴露多个 Agent（多张卡片），每个 Agent 绑定自己的卡片与 `AgentStreamHandler`，彼此运行时隔离。

1. 在 `pom.xml` 引入三个模块（版本由 `backend/agent/pom.xml` 的 `dependencyManagement` 管理）：

```xml
<dependency>
    <groupId>com.dzc</groupId>
    <artifactId>a2a-sdk-core</artifactId>
</dependency>
<dependency>
    <groupId>com.dzc</groupId>
    <artifactId>a2a-sdk-server</artifactId>
</dependency>
<dependency>
    <groupId>com.dzc</groupId>
    <artifactId>a2a-sdk-nacos</artifactId>
</dependency>
```

2. 在 `@Configuration` 类上启用装配，并为每个 Agent 提供一张协议卡片和一个 `A2aAgent` 绑定 Bean：

```java
@Configuration
@EnableA2aServer
@EnableNacosA2aRegistry
public class MyAgentConfig {

    @Bean
    public AgentCard orderAgentCard(@Value("${a2a.public-base-url}") String baseUrl) {
        return buildCard("order-agent", baseUrl + "/agents/order-agent/a2a");
    }

    @Bean
    public AgentCard expressAgentCard(@Value("${a2a.public-base-url}") String baseUrl) {
        return buildCard("express-agent", baseUrl + "/agents/express-agent/a2a");
    }

    /** 卡片名即路由段，每个 Agent 声明一个 A2aAgent Bean 绑定卡片与业务处理器。 */
    @Bean
    public A2aAgent orderA2aAgent(@Qualifier("orderAgentCard") AgentCard card,
            OrderAgentHandler handler) {
        return new A2aAgent(card, handler);
    }

    @Bean
    public A2aAgent expressA2aAgent(@Qualifier("expressAgentCard") AgentCard card,
            ExpressAgentHandler handler) {
        return new A2aAgent(card, handler);
    }

    // 业务模块自行声明 @Service 或 @Bean 的 AgentStreamHandler 实现
}
```

协议卡片里 `supportedInterfaces` 的接口地址必须与 SDK 暴露的路由一致（即 `.../agents/{卡片名}/a2a`）；Nacos 登记端点也由该地址推导，保证卡片、路由与注册信息同源。

`AgentStreamHandler` 提供两个方法：`answer(userInput)` 返回完整回答；`stream(userInput, consumer)` 按 `reasoning` / `answer` 通道推送 `AgentChunk`，每个通道最后一块标记 `last=true`。业务失败抛 `AgentException`，协议层统一映射为 A2A 错误。

3. 端点约定：

| 端点 | 说明 |
| --- | --- |
| `GET /agents/{agentId}/.well-known/agent-card.json` | 发现指定 Agent 的协议卡片 |
| `POST /agents/{agentId}/a2a` | 指定 Agent 的 JSON-RPC 端点（阻塞 SendMessage 与流式 SendStreamingMessage） |

`agentId` 取卡片 `name`，必须匹配 `[A-Za-z0-9][A-Za-z0-9._-]*`，且同一应用内不能重复；未知 `agentId` 返回 404。每个 Agent 拥有独立的执行器、任务存储与事件总线。

4. `application.yml` 配置对外地址与 Nacos（环境变量契约沿用 `NACOS_*`）：

```yaml
a2a:
  public-base-url: "${A2A_PUBLIC_BASE_URL:http://127.0.0.1:18090}"
  nacos:
    server-addr: "${NACOS_SERVER_ADDR:}"
    grpc-port-offset: "${NACOS_GRPC_PORT_OFFSET:1000}"
    namespace: "${NACOS_NAMESPACE:}"
    username: "${NACOS_USERNAME:nacos}"
    password: "${NACOS_PASSWORD:}"
```

`@EnableNacosA2aRegistry` 会收集应用内全部 `AgentCard` Bean 并逐张注册；`name + version` 不能重复，单张注册/注销失败只记日志，不影响其余卡片。`NACOS_SERVER_ADDR` 留空时跳过注册，本地卡片端点照常服务；Nacos 卡片由 `NacosAgentCardConverter` 从协议卡片 JSON 机械转换，不手写第二份字段映射。

## 调用端发现

1. 引入 `a2a-sdk-core` + `a2a-sdk-nacos`，在配置类上启用 `@EnableNacosA2aDiscovery`。
2. 注入 `NacosAgentCatalog`，`snapshot()` 返回 `Map<String, AgentCard>`（key 为 Nacos 登记名），启动预热 + 5 分钟 TTL 懒刷新，刷新失败沿用旧快照。
3. 目录内置过筛：只保留协议 1.0.x、JSONRPC 绑定、接口地址为 https 或回环 http 的智能体。
4. `NACOS_SERVER_ADDR` 留空时 `isEnabled()` 为 false，`snapshot()` 恒为空表。

## 构建

expressagent 独立于根 Reactor 构建；首次或修改 SDK 后，在 `backend/agent` 目录先安装父 POM 与 SDK：

```bash
mvn -B -N install
mvn -B -f a2a-sdk/pom.xml install
```

webagent 在根 Reactor 内，`mvn -B test -pl webagent -am` 会一起构建 SDK。
