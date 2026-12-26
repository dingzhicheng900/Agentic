# Spring Boot 编码规范

适用于本仓库所有 Spring Boot 模块。

## 启动类只负责应用启动

- 启动类只保留必要的启动与扫描注解、`main` 方法和启动所需的初始化调用。
- 将 `@Bean` 方法放在所属模块 `config` 包下职责明确的独立 `@Configuration` 类中。业务逻辑交给相应的业务组件。
- 不在启动类中编写 Agent 提示词、注册工具或实现拦截器。

以总控模块为例，[MasterControlApplication](../../backend/mastercontrol/src/main/java/com/dzc/mastercontrol/MasterControlApplication.java) 启动应用，[OrchestratorConfig](../../backend/mastercontrol/src/main/java/com/dzc/mastercontrol/config/OrchestratorConfig.java) 装配 `ModelGraphAgent`，配置提示词、工具和拦截器。
