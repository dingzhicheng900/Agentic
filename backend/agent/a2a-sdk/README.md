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

2. 在 `@Configuration` 类上启用装配，并提供协议卡片与业务 Handler 两个 Bean：

```java
@Configuration
@EnableA2aServer
@EnableNacosA2aRegistry
public class MyAgentConfig {

    @Bean
    public AgentCard myAgentCard(@Value("${a2a.public-url}") String publicUrl) {
        return AgentCard.builder()
                .name("my-agent")
                .description("能力描述")
                .version("1.0.0")
                // ... capabilities / skills / supportedInterfaces
                .build();
    }

    // 业务模块自行声明 @Service 或 @Bean 的 AgentStreamHandler 实现
}
```

`AgentStreamHandler` 提供两个方法：`answer(userInput)` 返回完整回答；`stream(userInput, consumer)` 按 `reasoning` / `answer` 通道推送 `AgentChunk`，每个通道最后一块标记 `last=true`。业务失败抛 `AgentException`，协议层统一映射为 A2A 错误。

3. `application.yml` 配置 A2A 地址与 Nacos（环境变量契约沿用 `NACOS_*`）：

```yaml
a2a:
  public-url: "${A2A_PUBLIC_URL:http://127.0.0.1:18090/a2a}"
  nacos:
    server-addr: "${NACOS_SERVER_ADDR:}"
    grpc-port-offset: "${NACOS_GRPC_PORT_OFFSET:1000}"
    namespace: "${NACOS_NAMESPACE:}"
    username: "${NACOS_USERNAME:nacos}"
    password: "${NACOS_PASSWORD:}"
```

`NACOS_SERVER_ADDR` 留空时跳过注册，本地卡片端点照常服务；注册失败只记错误不阻断启动。Nacos 卡片由 `NacosAgentCardConverter` 从协议卡片 JSON 机械转换，不手写第二份字段映射。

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
