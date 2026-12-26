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
