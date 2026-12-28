# Example · 用 Spring Boot 接入一个回显 Agent

这个示例创建一个独立的 `echo-agent` 工程。发送 `Hello A2A`，阻塞请求会一次返回原文，流式请求会分两次返回 `Hello` 和 ` A2A`。先用本机 HTTP 跑通两条路径，最后再按需接入 Nacos。

构建需要 JDK 21 和 Maven。验证命令使用 Windows 上的 PowerShell 7 和 `curl.exe`。示例只监听 `127.0.0.1:18090`，无需模型密钥、数据库或注册中心。已有 Spring Boot MVC 工程可直接参考依赖、处理器和配置类。模块选型与配置默认值见 [README](README.md)。

## 1. 安装 SDK 并创建工程

在仓库的 `backend/agent` 目录执行以下命令，先把父 POM 和 SDK 安装到本机 Maven 仓库。

```powershell
mvn -B -N install
mvn -B -f a2a-sdk/pom.xml install
```

在任意工作目录新建下列文件，使用 UTF-8 保存。示例独立构建，无需改动仓库的 `<modules>`。

```text
echo-agent/
├── pom.xml
└── src/main/
    ├── java/com/dzc/echo/
    │   ├── EchoApplication.java
    │   ├── EchoHandler.java
    │   └── config/EchoConfig.java
    └── resources/application.yml
```

### `pom.xml`

通过 `<relativePath/>` 从 Maven 仓库解析父 POM。应用提供 Web 容器，`a2a-sdk-server` 负责协议端点，并传递引入 `a2a-sdk-core`。

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
    <modelVersion>4.0.0</modelVersion>
    <parent>
        <groupId>com.dzc</groupId>
        <artifactId>agent</artifactId>
        <version>1.0-SNAPSHOT</version>
        <relativePath/>
    </parent>
    <artifactId>echo-agent</artifactId>

    <dependencies>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-web</artifactId>
        </dependency>
        <dependency>
            <groupId>com.dzc</groupId>
            <artifactId>a2a-sdk-server</artifactId>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
            </plugin>
        </plugins>
    </build>
</project>
```

### `src/main/resources/application.yml`

```yaml
server:
  address: 127.0.0.1
  port: 18090

a2a:
  public-url: "http://127.0.0.1:${server.port}/agents/echo-agent/a2a"
```

`a2a.public-url` 由下面的 `EchoConfig` 读取。它告诉调用方往哪里发消息，修改这个值不会改变 Spring MVC 的路由。改名时要同时修改 URL 中的 `echo-agent` 和卡片的 `name`。

## 2. 实现业务并绑定卡片

### `src/main/java/com/dzc/echo/EchoApplication.java`

```java
package com.dzc.echo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class EchoApplication {

    public static void main(String[] args) {
        SpringApplication.run(EchoApplication.class, args);
    }
}
```

### `src/main/java/com/dzc/echo/EchoHandler.java`

`stream` 在第一个空格前拆分正文，保留空格，确保拼接结果与 `answer` 一致。没有可拆分的空格时，一块就能完成回答。

```java
package com.dzc.echo;

import com.dzc.a2a.core.AgentChunk;
import com.dzc.a2a.core.AgentStreamHandler;
import org.springframework.stereotype.Service;

import java.util.function.Consumer;

@Service
public class EchoHandler implements AgentStreamHandler {

    @Override
    public String answer(String userInput) {
        return userInput;
    }

    @Override
    public void stream(String userInput, Consumer<AgentChunk> consumer) {
        String text = answer(userInput);
        int split = text.indexOf(' ');
        if (split > 0) {
            consumer.accept(new AgentChunk(AgentChunk.ANSWER, text.substring(0, split), false));
            text = text.substring(split);
        }
        consumer.accept(new AgentChunk(AgentChunk.ANSWER, text, true));
    }
}
```

接入真实流式模型时，按到达顺序把增量交给 `consumer`，等推送结束后再从 `stream` 返回。执行器会在方法返回时检查是否收到过 `answer` 分块。可参考 [ExpressAgentHandler](../expressagent/src/main/java/com/dzc/expressagent/express/ExpressAgentHandler.java) 的实现。

### `src/main/java/com/dzc/echo/config/EchoConfig.java`

`AgentCard` 描述对外能力，`A2aAgent` 将卡片与业务处理器绑定。`@EnableA2aServer` 根据绑定创建路由，无需另写 Controller。

```java
package com.dzc.echo.config;

import com.dzc.a2a.server.EnableA2aServer;
import com.dzc.a2a.server.a2a.A2aAgent;
import com.dzc.echo.EchoHandler;
import org.a2aproject.sdk.spec.AgentCapabilities;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.a2aproject.sdk.spec.AgentSkill;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration(proxyBeanMethods = false)
@EnableA2aServer
public class EchoConfig {

    @Bean
    public AgentCard echoAgentCard(@Value("${a2a.public-url}") String publicUrl) {
        return AgentCard.builder()
                .name("echo-agent")
                .description("原样返回用户输入的文本。")
                .version("1.0.0")
                .capabilities(AgentCapabilities.builder().streaming(true).build())
                .defaultInputModes(List.of("text/plain"))
                .defaultOutputModes(List.of("text/plain"))
                .skills(List.of(AgentSkill.builder()
                        .id("echo")
                        .name("文本回显")
                        .description("返回原文，用于检查阻塞和流式调用。")
                        .tags(List.of("echo"))
                        .build()))
                .supportedInterfaces(List.of(new AgentInterface("JSONRPC", publicUrl, null, "1.0")))
                .build();
    }

    @Bean
    public A2aAgent echoAgent(@Qualifier("echoAgentCard") AgentCard card, EchoHandler handler) {
        return new A2aAgent(card, handler);
    }
}
```

其中 `1.0.0` 是业务卡片版本，`1.0` 是 A2A 协议版本。`@Qualifier` 指向卡片 Bean 的名称，HTTP 路由使用卡片里的 `echo-agent`。

## 3. 启动并验证

在 `echo-agent` 目录启动应用。保留这个终端，在另一个 PowerShell 窗口依次执行下面三段验证命令。

```powershell
mvn -B spring-boot:run
```

### 读取卡片

```powershell
$base = 'http://127.0.0.1:18090/agents/echo-agent'
$card = Invoke-RestMethod "$base/.well-known/agent-card.json"
$card.name
$card.supportedInterfaces[0]
$url = $card.supportedInterfaces[0].url
```

确认名称为 `echo-agent`，首个接口的 `protocolBinding` 为 `JSONRPC`、`protocolVersion` 为 `1.0`、`url` 为 `http://127.0.0.1:18090/agents/echo-agent/a2a`。下面直接使用卡片返回的地址。

### 阻塞调用

```powershell
$body = @'
{
  "jsonrpc": "2.0",
  "id": "req-1",
  "method": "SendMessage",
  "params": {
    "message": {
      "messageId": "msg-1",
      "role": "ROLE_USER",
      "parts": [{"kind": "text", "text": "Hello A2A"}]
    }
  }
}
'@
$reply = Invoke-RestMethod -Uri $url -Method Post -Body $body `
    -ContentType 'application/json' -Headers @{ 'A2A-Version' = '1.0' }
if ($reply.error) { throw $reply.error.message }
$reply.result.task.status.state
$reply.result.task.artifacts[0].parts[0].text
```

应依次输出 `TASK_STATE_COMPLETED` 和 `Hello A2A`。如果 HTTP 状态是 200 但没有正文，先查看 `$reply.error` 和 `$reply.result.task.status`。

### 流式调用

继续使用上面的请求体，修改方法名和两处 ID。`curl.exe -N` 会逐帧显示 SSE，`@-` 让 curl 从标准输入读取 JSON。

```powershell
$request = $body | ConvertFrom-Json
$request.method = 'SendStreamingMessage'
$request.id = 'req-2'
$request.params.message.messageId = 'msg-2'
$request | ConvertTo-Json -Depth 8 -Compress | curl.exe -sS -N "$url" `
    -H 'Content-Type: application/json' -H 'A2A-Version: 1.0' --data-binary '@-'
```

检查每条 `data:` 后的 JSON。除任务状态事件外，应看到两条 `result.artifactUpdate`。它们的 `artifact.artifactId` 相同，`artifact.metadata.channel` 都是 `answer`。

| 分块 | `artifact.parts[0].text` | `append` | `lastChunk` |
| --- | --- | --- | --- |
| 第一块 | `"Hello"` | `false` | `false` |
| 第二块 | `" A2A"`（保留开头的空格） | `true` | `true` |

拼接后应得到 `Hello A2A`，随后 `result.statusUpdate.status.state` 变为 `TASK_STATE_COMPLETED`。`lastChunk` 只表示该通道结束。验证完成后，在服务终端按 `Ctrl+C` 停止应用。

## 4. 可选扩展

### 同一应用提供第二个 Agent

在 `application.yml` 的 `a2a` 下添加 `second-url`，保留原有的 `public-url`。

```yaml
a2a:
  public-url: "http://127.0.0.1:${server.port}/agents/echo-agent/a2a"
  second-url: "http://127.0.0.1:${server.port}/agents/echo-two/a2a"
```

在 `EchoConfig` 内追加两个 Bean。这里复用处理器演示路由隔离，实际业务可以换成另一个 `AgentStreamHandler`。

```java
@Bean
public AgentCard secondCard(@Qualifier("echoAgentCard") AgentCard original,
        @Value("${a2a.second-url}") String url) {
    return AgentCard.builder(original)
            .name("echo-two")
            .supportedInterfaces(List.of(new AgentInterface("JSONRPC", url, null, "1.0")))
            .build();
}

@Bean
public A2aAgent secondAgent(@Qualifier("secondCard") AgentCard card, EchoHandler handler) {
    return new A2aAgent(card, handler);
}
```

重启后，将上面验证命令中的 `$base` 改成 `http://127.0.0.1:18090/agents/echo-two`，重新读取卡片并调用。原来的 `echo-agent` 仍可独立访问。

### 通过 Nacos 注册与发现

注册方和调用方都在 `<dependencies>` 中添加下列依赖，版本由本例的父 POM 管理。

```xml
<dependency>
    <groupId>com.dzc</groupId>
    <artifactId>a2a-sdk-nacos</artifactId>
</dependency>
```

两端都在 `src/main/resources/application-nacos.yml` 中配置同一个 Nacos 3 AI Registry 和命名空间。下面的变量来自启动进程的环境，本例没有导入 `.env`。

```yaml
a2a:
  nacos:
    # Nacos 地址（可选，留空禁用），示例 NACOS_SERVER_ADDR=127.0.0.1:8848
    server-addr: "${NACOS_SERVER_ADDR:}"
    # gRPC 端口偏移（可选），示例 NACOS_GRPC_PORT_OFFSET=1000
    grpc-port-offset: "${NACOS_GRPC_PORT_OFFSET:1000}"
    # 命名空间 ID（可选，留空为 public），示例 NACOS_NAMESPACE=a2a-demo
    namespace: "${NACOS_NAMESPACE:}"
    # 用户名（可选），示例 NACOS_USERNAME=nacos
    username: "${NACOS_USERNAME:nacos}"
    # 密码（可选，按服务端要求提供），示例 NACOS_PASSWORD=your-password
    password: "${NACOS_PASSWORD:}"
```

**注册方**在 `EchoConfig` 上增加 `@EnableNacosA2aRegistry`，导入 `com.dzc.a2a.nacos.config.EnableNacosA2aRegistry`。沿用已有的 `AgentCard` Bean 即可。以本机 Nacos 和已创建的 `a2a-demo` 命名空间为例，在服务终端运行以下命令。

```powershell
$env:NACOS_SERVER_ADDR = '127.0.0.1:8848'
$env:NACOS_NAMESPACE = 'a2a-demo'
mvn -B spring-boot:run "-Dspring-boot.run.profiles=nacos"
```

**调用方**在自己的 Spring 配置类上增加 `@EnableNacosA2aDiscovery`，导入 `com.dzc.a2a.nacos.config.EnableNacosA2aDiscovery`，并同样设置环境变量、启用 `nacos` profile。通过构造器注入 `com.dzc.a2a.nacos.discovery.NacosAgentCatalog`，将其保存为 `catalog` 字段，在业务方法中按登记名查找卡片。

```java
AgentCard card = catalog.snapshot().get("echo-agent");
if (card == null) {
    throw new IllegalStateException("未发现 echo-agent");
}
AgentInterface endpoint = card.supportedInterfaces().getFirst();
```

`endpoint.url()` 应与第 3 步的 `$url` 一致。可以把这个地址赋给 `$url` 再发一次消息，或参考 WebAgent 的 [A2aDelegateTool](../webagent/src/main/java/com/dzc/webagent/a2a/A2aDelegateTool.java) 用 `JSONRPCTransport` 调用。

本例的回环地址仅适合同机联调。跨主机时，需要让服务可被调用方访问，并在卡片中公布可达的 HTTPS 地址。若注册成功却查不到卡片，检查命名空间 ID、地址过滤规则和 [目录缓存](README.md#nacos-注册与发现)。
