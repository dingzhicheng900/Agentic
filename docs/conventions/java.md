# Java 编码规范

适用于本仓库所有 Java 模块的生产代码和测试代码。

## 显式声明局部变量类型

禁止使用 `var` 推导局部变量类型。声明变量时写明类型及泛型参数，方便读者直接确认方法返回值的类型。循环变量和 try-with-resources 中的资源变量同样遵循此规则。

以 [GraphController](../../backend/mastercontrol/src/main/java/com/dzc/mastercontrol/controller/GraphController.java) 中的总控调用为例。

```java
// 正确
AgentRunResult<String> result = orchestrator.result(request.question());
```

```java
// 禁止
var result = orchestrator.result(request.question());
```

## 固定文案使用命名占位符模板

- 禁止用 `StringBuilder` 逐段拼接固定文案，也禁止用位置占位符（`String.formatted`、`MessageFormat`）组织多字段模板；字段较多时参数容易对错位。
- 将模板常量集中放在所属模块的 `template` 包下，独立成无状态工具类；业务类只负责查数据和委托渲染，不内嵌文案拼装逻辑。
- 使用 Java 文本块定义模板，配合 Spring 自带的 `PropertyPlaceholderHelper` 做 `${name}` 命名占位符替换，不新增 ST4、Thymeleaf 等模板引擎依赖，也不使用仍为 preview 的 JDK 字符串模板语法。
- 重复结构拆成子模板逐行渲染后再用 `Collectors.joining("\n")` 传入主模板，保证模板常量与最终输出格式一一对应。

例如，[ExpressAgent 的轨迹播报模板](../../backend/agent/expressagent/src/main/java/com/dzc/expressagent/express/template/TrajectoryTemplate.java) 将整票播报和单节点播报拆成两个模板常量，`MockTrajectoryStore` 只调用 `TrajectoryTemplate.render(...)`。

```java
private static final PropertyPlaceholderHelper PLACEHOLDER =
        new PropertyPlaceholderHelper("${", "}");

private static final String NODE = "[${time}] ${place} ${action}";
```

## Javadoc 注释只用于声明

- `/** ... */` Javadoc 注释必须紧贴类、方法、字段等可声明元素，用于生成文档。
- 禁止在 record 组件、方法参数等非声明位置使用 `/** ... */`，否则属于悬空 Javadoc 注释（IntelliJ 提示「悬空的 Javadoc 注释」），应替换为 `/* ... */` 块注释或 `//` 行注释。
- record 组件的说明可以统一写在 record 类级 Javadoc 的 `@param` 标签中，或逐项使用块注释说明字段含义。

例如，[NacosRegistryProperties](../../backend/agent/expressagent/src/main/java/com/dzc/expressagent/config/nacos/NacosRegistryProperties.java) 的 record 组件说明使用 `/* ... */` 块注释。

```java
/* Nacos 服务地址；留空 = 不注册，保持本地直连模式。 */
String serverAddr,
```
