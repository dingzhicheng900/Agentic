# a2a-sdk-core 架构设计说明

> 本文档仅供人类阅读，用于理解 `a2a-sdk-core` 的定位、契约与设计取舍，不参与编译和运行，也不作为 AI 编程代理的上下文指令。工程接入步骤见上级目录的 [README.md](../README.md)。

## 1. 模块定位

`a2a-sdk-core` 是 `a2a-sdk` 三个模块中的最底层，只定义「协议基座如何调用 Agent 业务层」这一件事。它把业务模块与 A2A 协议、Nacos、Spring 完全解耦，是 `a2a-sdk-server` 与 `a2a-sdk-nacos` 共同依赖的最小契约层。

| 项目 | 约定 |
| --- | --- |
| Maven 坐标 | `com.dzc:a2a-sdk-core` |
| 包名 | `com.dzc.a2a.core` |
| 编译期依赖 | 无（仅测试期使用 JUnit Jupiter） |
| 运行期依赖 | 无 Spring、无 Nacos、无官方 A2A SDK |
| 内容规模 | 3 个类型：1 个接口、1 个 record、1 个异常 |

设计原则是「最小抽取」：只收敛各 Agent 接入 A2A 1.0 服务端时真正重复的业务契约，不预先抽象接口层次，也不把协议模型的字段搬进 core。

## 2. 模块边界与依赖关系

```
                     a2a-sdk-core
                AgentStreamHandler / AgentChunk / AgentException
                      ▲                          ▲
                      │                          │
             a2a-sdk-server                a2a-sdk-nacos
      （A2A 1.0 装配与 JSON-RPC/SSE）   （Nacos 3 注册与发现）
                      ▲                          ▲
                      └──────────┬───────────────┘
                                 │
                      业务 Agent 模块
               （expressagent / webagent / 其他新 Agent）
```

- 依赖方向固定为 `core ← server`、`core ← nacos`，`server` 与 `nacos` 之间互不依赖。
- core 不知道 HTTP、JSON-RPC、SSE、AgentCard 等协议概念，也不认识 Spring Bean 或 Nacos 客户端；它只表达「输入一段用户文本，产出回答或增量」。
- 业务模块实现 core 的 `AgentStreamHandler` 即可被 `a2a-sdk-server` 装配；`a2a-sdk-nacos` 只消费官方 `AgentCard`，与 core 的业务契约没有直接耦合。

## 3. 核心模型详解

### 3.1 AgentStreamHandler —— 协议层调用业务层的唯一入口

```java
public interface AgentStreamHandler {
    String answer(String userInput);
    void stream(String userInput, Consumer<AgentChunk> consumer);
}
```

这是整个 SDK 的端口（Port）。业务模块提供实现（通常声明为 Spring `@Service` 或 `@Bean`），`a2a-sdk-server` 的 `A2aExecutor` 负责把 A2A 请求转成对这两个方法的调用。

| 方法 | 语义 | 调用方 | 返回/输出约定 |
| --- | --- | --- | --- |
| `answer(userInput)` | 阻塞调用：等待模型与工具循环全部结束后一次性返回 | `A2aExecutor.blockingAnswer` | 返回非空回答正文；空内容视为失败 |
| `stream(userInput, consumer)` | 流式调用：把思考与正文增量逐块推给 `consumer` | `A2aExecutor.streamAnswer` | 每个通道最后一块的 `last=true`；至少要有 `answer` 通道内容 |

契约细节：

1. **单轮文本输入**：只接收 `userInput` 字符串，不暴露 A2A 的 `Message`、`Part`、`Task` 等协议对象。多轮会话、任务状态、文件等能力目前不在契约范围内。
2. **流式采用回调而非 `Flow.Publisher`**：`Consumer<AgentChunk>` 对业务实现最轻量，业务代码不必理解 Reactive Streams 的订阅与背压；协议适配、SSE 分帧与取消订阅全部留在 `a2a-sdk-server`。
3. **阻塞与流式分离**：两条路径互不模拟。阻塞路径要求返回完整正文，流式路径不要求业务层自己拼出全文；`A2aExecutor` 分别校验「回答非空」与「至少收到过 answer 通道分块」。
4. **实现方无需关心线程模型**：`stream` 在 SDK 提供的虚拟线程执行器中同步执行，实现方按普通阻塞循环推送即可。

### 3.2 AgentChunk —— 流式增量模型

```java
public record AgentChunk(String channel, String delta, boolean last) {
    public static final String REASONING = "reasoning";
    public static final String ANSWER = "answer";
}
```

| 字段 | 含义 | 约束 |
| --- | --- | --- |
| `channel` | 增量所属通道 | 非空；约定取 `REASONING`（思考过程）或 `ANSWER`（最终回答） |
| `delta` | 本块增量文本 | 非空、非空串；构造时校验 |
| `last` | 是否为该通道的最后一块 | 由业务实现负责在通道结束时标记 |

设计说明：

- **通道是协议层可识别的元数据**。`A2aExecutor` 按 `channel` 为每个通道维护独立 artifact：同一通道的所有分块复用同一个 `artifactId`，首块 `append=false`，后续 `append=true`，`last` 透传为 artifact 的最后一块标记。调用方因此可以分别消费思考流与正文流。
- **`last` 由业务层给出**。因为只有业务实现知道某个通道何时结束；SDK 不替业务层猜测。参考实现 `ExpressAgentHandler` 通过缓冲每个通道的最后一块，在流结束时补发 `last=true`。
- **构造器做最小防御**：拒绝空白 `channel` 与空 `delta`，避免协议层产生无意义的 artifact 分块；但通道名只约束为「非空白」，未用枚举封死，保留扩展通道的空间（当前协议层与调用端约定只消费 `reasoning` 与 `answer`）。
- **record 不可变**：分块跨线程传递时无需拷贝。

### 3.3 AgentException —— 面向调用方的受控失败

```java
public class AgentException extends RuntimeException {
    public AgentException(String message);
    public AgentException(String message, Throwable cause);
}
```

- 表示业务层**可预期**的失败（参数为空、模型无返回、上游调用失败等），`message` 直接面向调用方，不应包含堆栈、内部地址或敏感信息。
- 继承 `RuntimeException`，避免业务实现到处声明受检异常，也便于在 lambda 中抛出。
- 协议层统一映射：`AgentException` 的消息原样作为 A2A 错误消息返回；其他未预期 `RuntimeException` 只记日志，对外返回固定文案，避免泄漏内部细节。
- 业务实现可以把底层异常作为 `cause` 传入以便日志排查，但 `cause` 不会传给调用方。

## 4. 运行时数据流

### 4.1 阻塞路径（SendMessage）

```
A2aController
  └─ JSONRPCHandler.onMessageSend
       └─ DefaultRequestHandler
            └─ A2aExecutor.execute（非流式标记）
                 └─ AgentStreamHandler.answer(userInput) -> String
                      └─ emitter.addArtifact(TextPart(answer), channel=answer, last=true)
                           └─ emitter.complete()
```

### 4.2 流式路径（SendStreamingMessage）

```
A2aController（SSE ResponseBodyEmitter）
  └─ JSONRPCHandler.onMessageSendStream
       └─ DefaultRequestHandler（事件总线 / 任务存储）
            └─ A2aExecutor.execute（ServerCallContext.state 带流式标记）
                 └─ AgentStreamHandler.stream(userInput, consumer)
                      └─ consumer.accept(AgentChunk)
                           └─ 按 channel 累积 artifact：
                                同通道首块 append=false，后续 append=true，last 透传
                                    └─ emitter.complete()
                                         └─ SSE 逐帧推给调用方
```

`A2aExecutor` 用 `ServerCallContext.state` 中的 `a2a.streaming` 标记区分两条路径，因此 Controller 与执行器共用同一个执行器实现。流式过程中客户端断开时，Controller 取消订阅并通知 SDK 停止事件消费。

## 5. 错误语义映射

`a2a-sdk-core` 只抛 `AgentException`，具体到 A2A JSON-RPC 错误的映射由 `a2a-sdk-server` 的 `A2aExecutor` 完成：

| 业务层情况 | 协议层表现 |
| --- | --- |
| `userInput` 为空白 | `A2AError(-32602, "查询内容为空")` |
| `answer` 返回空白 | `A2AError(-32000, "Agent 未返回内容，请稍后重试")` |
| 流式未产生任何 `answer` 分块 | `A2AError(-32000, "Agent 未返回内容，请稍后重试")` |
| 抛出 `AgentException` | `A2AError(-32000, 异常消息原样返回)` |
| 抛出其他 `RuntimeException` | 记录错误日志，返回 `A2AError(-32000, "Agent 处理失败，请稍后重试")` |

业务实现只需保证「成功返回非空正文 / 至少推送 answer 分块，失败抛带可读消息的 `AgentException`」，无需了解错误码。

## 6. 接入示例

业务模块提供 `AgentStreamHandler` 实现即可，其余协议装配由 `@EnableA2aServer` 完成：

```java
@Service
public class DemoAgentHandler implements AgentStreamHandler {

    @Override
    public String answer(String userInput) {
        // 调用模型/工具，返回完整回答
        return callModel(userInput);
    }

    @Override
    public void stream(String userInput, Consumer<AgentChunk> consumer) {
        // 逐块推送思考与正文；每个通道结束前发送 last=true 的块
        consumer.accept(new AgentChunk(AgentChunk.REASONING, "思考片段", false));
        consumer.accept(new AgentChunk(AgentChunk.REASONING, "思考结束", true));
        consumer.accept(new AgentChunk(AgentChunk.ANSWER, "回答片段", false));
        consumer.accept(new AgentChunk(AgentChunk.ANSWER, "回答结束", true));
    }
}
```

参考实现见 `expressagent` 模块的 `ExpressAgentHandler`（阻塞调用与流式分块、通道 `last` 标记的完整写法）。

## 7. 设计取舍与演进边界

### 已做的取舍

1. **极简契约，不预置扩展点**：没有为多模态、多轮会话、鉴权上下文、工具回调预留接口参数。新增参数会强制所有实现类修改，等到真实需求出现再演进。
2. **回调式流式**：相比 `Flow.Publisher`，实现更简单；代价是业务层不能向上游传递背压，但当前 SSE 场景下消费速度足够，取消语义由协议层负责。
3. **异常而非结果对象**：成功路径直接返回文本或推送分块，失败统一抛 `AgentException`，避免每个调用点处理包装类型。
4. **core 不依赖官方 A2A SDK**：协议模型（`AgentCard`、`Message` 等）留在 `server`/`nacos`，保证 core 可以被非协议场景复用，也避免 SDK 升级波及业务契约。

### 什么该放进 core，什么不该

| 放进 core | 不放进 core |
| --- | --- |
| 所有 Agent 业务实现都要实现的稳定契约 | Spring 注解、Bean 装配、HTTP/JSON-RPC/SSE 处理 |
| 与协议版本无关的增量模型与错误语义 | `AgentCard`、`Message`、`Task` 等 A2A 协议模型 |
| 无第三方依赖的纯 Java 类型 | Nacos 客户端、服务发现、注册逻辑 |

当新的业务需求确实要求所有 Agent 共同遵守时，才向 core 增加契约；单一业务模块的特殊能力应留在该模块内部实现。

## 8. 文件清单

| 文件 | 职责 |
| --- | --- |
| `src/main/java/com/dzc/a2a/core/AgentStreamHandler.java` | 协议层调用业务层的唯一入口，定义阻塞与流式两个方法 |
| `src/main/java/com/dzc/a2a/core/AgentChunk.java` | 流式增量 record，含 `reasoning` / `answer` 通道常量与构造校验 |
| `src/main/java/com/dzc/a2a/core/AgentException.java` | 面向调用方的业务受控异常 |
| `pom.xml` | 仅声明测试期 JUnit 依赖，无任何编译期第三方依赖 |
