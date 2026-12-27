# Spring Boot 编码规范

适用于本仓库所有 Spring Boot 模块。

## 启动类只负责应用启动

- 启动类只保留必要的启动与扫描注解、`main` 方法和启动所需的初始化调用。
- 将 `@Bean` 方法放在所属模块 `config` 包下职责明确的独立 `@Configuration` 类中。业务逻辑交给相应的业务组件。
- 不在启动类中编写 Agent 提示词、注册工具或实现拦截器。

以总控模块为例，[MasterControlApplication](../../backend/mastercontrol/src/main/java/com/dzc/mastercontrol/MasterControlApplication.java) 启动应用，[OrchestratorConfig](../../backend/mastercontrol/src/main/java/com/dzc/mastercontrol/config/OrchestratorConfig.java) 装配 `ModelGraphAgent`，配置提示词、工具和拦截器。

## Controller 的异常响应由全局异常处理类统一管理

- 禁止在 Controller 中声明 `@ExceptionHandler` 方法，或通过 `try-catch` 手动组装异常响应。
- 在所属模块的 `exception` 包下使用 `@RestControllerAdvice` 标注 `GlobalExceptionHandler`，通过 `@ExceptionHandler` 按异常类型统一设置 HTTP 状态码和响应体。

例如，总控模块的 [GlobalExceptionHandler](../../backend/mastercontrol/src/main/java/com/dzc/mastercontrol/exception/GlobalExceptionHandler.java) 将 `RunException` 映射为 HTTP 502，并在 `ProblemDetail` 中保留 `runId`，方便关联调用日志。

## 拦截器使用独立实现类

- 在所属模块的 `interceptor` 包下定义独立的拦截器实现类，按职责命名。禁止在配置类中用静态工厂方法、内联 Lambda 或匿名类实现拦截逻辑。
- 使用 `@Component` 将拦截器交给 Spring 管理。配置类通过 `@Bean` 方法参数注入拦截器，只负责注册和装配。

例如，[ToolCallLoggingInterceptor](../../backend/mastercontrol/src/main/java/com/dzc/mastercontrol/interceptor/ToolCallLoggingInterceptor.java) 实现 `ToolCallInterceptor`，记录工具调用日志。`OrchestratorConfig` 通过 `.interceptor(loggingInterceptor)` 注册该实例。

## 类日志优先使用 Lombok 的 `@Slf4j`

- 禁止手写当前类的 `Logger` 字段或通过 `LoggerFactory.getLogger(当前类.class)` 初始化日志对象。
- 在需要记录日志的类上添加 `@Slf4j`（`lombok.extern.slf4j.Slf4j`），直接使用生成的 `log` 字段，如 `log.info("runId={}", runId)`。

## 应用配置优先使用 .yml，逐项标注环境变量示例

- 禁止使用 `.properties` 文件存放 Spring Boot 应用配置。主配置优先使用 `application.yml`，环境配置优先使用 `application-{profile}.yml`。
- 每个环境变量都要在对应配置项上方用注释说明用途、是否必填，并给出 `变量名=示例值`。即使已有默认值，也要写明示例。
- 密钥、密码等敏感值只用占位符演示，不写入真实凭据。必填变量使用 `${变量名}`，不要把示例值设为默认值。

例如，[总控模块的 application.yml](../../backend/mastercontrol/src/main/resources/application.yml) 区分了必填的密钥和可选的服务地址。

```yml
spring:
  ai:
    openai:
      # 模型服务密钥（必填），示例 OPENAI_API_KEY=your-api-key
      api-key: "${OPENAI_API_KEY}"
      # API 根地址（可选），示例 OPENAI_BASE_URL=https://api.openai.com/v1
      base-url: "${OPENAI_BASE_URL:https://api.openai.com/v1}"
```

## 使用 Spring Boot 原生机制读取 .env

- 在 `application.yml` 中通过 `spring.config.import` 导入 `.env`，通过 `${变量名}` 或 `${变量名:默认值}` 引用配置。禁止引入 `dotenv-java`、编写 `AppEnv` 等加载器或用 `System.setProperty` 批量导出配置。
- 同名变量优先使用系统环境变量，其次读取 `.env`，最后使用占位符中的默认值。`optional:` 允许缺少文件，必填变量仍需提供。
- `[.properties]` 指定 `.env` 的解析格式。每行写一项 `KEY=value`，值不加包裹引号，注释单独占一行。真实凭据只放在本地或部署环境中，仓库只提交脱敏的 `.env.example`。
- 默认测试应独立于开发机的 `.env`。使用测试配置覆盖密钥、关闭 Nacos 注册等外部调用，真实服务联调由显式开关启用。

默认按进程工作目录读取，参见 [MasterControl 配置](../../backend/mastercontrol/src/main/resources/application.yml)。

```yml
spring:
  config:
    import: "optional:file:./.env[.properties]"
```

多个模块共享 `.env` 时，将 Maven 和 IDE 的运行工作目录设为共享文件所在目录。需要支持其他启动目录时，可用模块专属配置项指定路径，避免在 Java 中逐级查找文件。

例如，[ExpressAgent 的 Maven 配置](../../backend/agent/expressagent/pom.xml) 将 `spring-boot:run` 的工作目录设为 `backend/agent`。[应用配置](../../backend/agent/expressagent/src/main/resources/application.yml) 也支持通过 JVM 参数 `-Dexpressagent.env-dir=D:/WorkSpace/Agentic/backend/agent` 指定目录。

```yml
spring:
  config:
    # .env 所在目录（可选），默认使用工作目录，示例 EXPRESSAGENT_ENV_DIR=D:/WorkSpace/Agentic/backend/agent
    import: "optional:file:${expressagent.env-dir:.}/.env[.properties]"
```

## 使用当前依赖版本推荐的配置属性

- 禁止新增已弃用的配置属性。修改配置或升级依赖时，检查涉及的属性是否已弃用。
- 按模块实际使用的依赖版本查阅配置元数据中的 `deprecation.replacement` 或官方迁移指南。使用推荐的替代属性，移除旧属性，并验证新配置实际生效。

例如，总控模块使用 Spring AI 2.1.1，应将已弃用的 `spring.ai.openai.chat.options.model` 替换为 [`spring.ai.openai.chat.model`](https://docs.spring.io/spring-ai/reference/integrations/models/openai/chat.html#_configuration_properties)，保留 `OPENAI_MODEL` 环境变量和原有默认值。
