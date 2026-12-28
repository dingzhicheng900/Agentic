# A2UI 画面动作回传协议

> 面向人的契约说明，不参与编译、不作 AI 代理指令。
> 描述"用户在 A2UI 画面上点击按钮后，动作如何回到对话、落库与回放"的完整链路。
> 这是本项目自定义契约：官方 A2UI 1.0 规范只定义界面描述与 `Action` 结构，官方调研文档
> （agentscope-java v2.0.5）未覆盖动作回传的传输与持久化，本协议即权威定义。
> 改动链路任何一端前先对照本文档；两端契约由 `A2uiActionInputTest`（后端）与
> `action-send.test.ts`（前端）钉住。

## 1. 链路总览

```text
用户点击画面上的 Button（action: { event: { name, context } }）
  │  @a2ui/web_core MessageProcessor 的 action handler 生成动作载荷
  ▼
前端 action-send（frontend/agent/src/adapters/a2ui/action-send.ts）
  ├─ append 一条用户操作消息（kind=user_action，content = 展示摘要）
  └─ 同一条消息挂 runConfig: { custom: { a2uiAction: { userAction } } }
  │  AG-UI 客户端把 runConfig.custom 透传为 forwardedProps.runConfig
  ▼
后端 ChatService.run → A2uiActionInput.extract(forwardedProps)
  ├─ 注入文本（动作 JSON 包在固定前缀里）作为一条用户消息喂给模型
  └─ 动作 JSON 落库（见 §4）
  ▼
模型看到动作内容，继续对话（如再画一张画面）
```

## 2. 动作载荷（userAction）字段

| 字段 | 类型 | 说明 |
|---|---|---|
| `name` | string | 动作名，来自 Button 的 `action.event.name`（如 `ask_user_submit`） |
| `surfaceId` | string | 动作所在画面 id（后端从 toolCallId 派生，见 `A2uiSurfaces.surfaceIdFor`） |
| `sourceComponentId` | string | 被点击组件的 id，刷新回填时按它找 `@path` 绑定 |
| `timestamp` | string | 动作发生时刻（ISO 8601，前端生成） |
| `context` | object | 动作上下文：键 → 字面量，或 `{"@path": "/..."}` 绑定取到的 dataModel 值 |
| `userMessage` | string? | 可选的展示文本；有值时用户操作消息的 content 直接用它 |

`context` 的值来自画面 dataModel（经 `@path` 绑定）或模型写死的字面量，是**客户端数据**。

## 3. 传输位置与限制

- **新传输**：`forwardedProps.runConfig.a2uiAction`（前端 `runConfig.custom` 经 AG-UI 客户端解包后的形状）。
- **旧传输（保留兼容）**：`forwardedProps.a2uiAction` 顶层键。两处同时存在时**顶层优先**。
- 两处都是 `a2uiAction.userAction` 两层包裹，`userAction` 才是 §2 的载荷。
- **体积上限 16 KB**（序列化后）：超过按 HTTP 400 拒绝（`ErrorCode.ACTION_TOO_LARGE`）。
- 动作随一次普通 run 请求一起到达：动作运行与普通发言运行在同一入口（`ChatService.run`），
  同一会话的并发保护（SESSION_BUSY）对两者一致。

## 4. 服务端处理与信任边界

`A2uiActionInput.extract`（`backend/agent/webagent/.../a2ui/A2uiActionInput.java`）是后端唯一入口：

1. **喂模型的只有注入文本**：固定前缀（"用户刚在对话界面的卡片上做了操作…"）+ 动作 JSON。
   动作是客户端传来的不可信文本，只作为消息内容进入模型上下文，**不触发任何服务端动作**。
2. **落库一条用户操作消息**（`SessionService.recordUserAction`，起流前写入，断连/出错也有记录）：
   - `messages.kind = user_action`；
   - `content` = 展示文本：客户端随动作带来的 `userMessage` 优先（不可信，纯展示用途），
     否则用服务端摘要兜底；
   - `messages.a2ui` 列 = 动作 JSON 原文；
   - 该消息**不进模型上下文**（模型看到的只有 §4.1 的注入文本），刷新后由前端用它恢复展示。
3. **展示摘要格式**（`userMessage` 缺省时）：`已通过界面卡片提交（动作名）：k=v、k=v`；
   集合值用「、」连接，其余非原始值序列化成 JSON；总长超 200 字符截断加「…」。
   格式以前端 `summarizeA2uiAction` 为准，后端 `A2uiActionInput.summary` 保持一致。

## 5. 前端行为约束

- **画面锁定**：同一画面首次提交后锁定只读，防重复提交；同一时刻最多排队一个动作。
- **排队**：模型生成中点击提交先排队，空闲沿到达后再发送。
- **失败不回滚**：append 失败时消息气泡已出现但不回滚，画面保持锁定；刷新后以数据库为准
  （失败没有落库行，画面恢复可编辑）。

## 6. 刷新回放与数据回填

1. 后端把每轮成功下发的画面记录（toolCallId/toolName/surfaceId/operations，含失败提示卡）
   随 assistant 消息存进 `messages.a2ui`；刷新时前端先 `sessionA2ui.replay(...)` 把画面喂给渲染器。
2. 前端再把 `kind=user_action` 的消息还原为"已提交"状态：
   按 `sourceComponentId` 在画面组件树里找该组件 `action.context` 的 `@path` 绑定，
   每个绑定键生成一条官方 `updateDataModel` 操作把所选值回填进画面（`submittedUpdateOperations`）。
   没有绑定的键（自由文本按钮等）跳过。
   这是 `updateDataModel` 在本系统里唯一的生产方——后端不产出 update 消息（见
   `src/main/resources/a2ui/_来源与说明.md` 契约边界）。
3. 老会话没有 `tool_calls` 时，前端还能从 `messages.a2ui` 合成占位工具调用（历史兼容路径）。

## 7. 动作形状的唯一性

画面里动作的标准形状只有 `action: { event: { name, context } }`（A2UI 1.0 schema 的
`Action` 定义，后端校验器只放行它）。前端 `actionBindingsOf` 额外兼容平铺写法
`action: { name, context }`，**仅为个别历史落库数据的回放**，新链路不得依赖。

## 8. 相关文件

| 端 | 文件 | 职责 |
|---|---|---|
| 前端 | `frontend/agent/src/adapters/a2ui/action-send.ts` | 动作发送（摘要、排队、runConfig 透传） |
| 前端 | `frontend/agent/src/adapters/a2ui/a2ui-mapping.ts` | 载荷类型、绑定查找、回填操作、平铺兼容 |
| 前端 | `frontend/agent/src/features/thread/SessionThread.tsx` | action handler → 发送方接线 |
| 前端 | `frontend/agent/src/adapters/runtime/use-session-runtime.ts` | 刷新回放入口 |
| 后端 | `a2ui/A2uiActionInput.java` | 提取、注入文本、摘要、16 KB 限制 |
| 后端 | `chat/ChatService.java` | 动作运行识别、落库调用、注入模型 |
| 后端 | `chat/SessionService.java` | `recordUserAction` 落库 |
| 后端 | `a2ui/A2uiSurfaces.java` | `ask_user` 动作名与画面构造 |
| 测试 | `A2uiActionInputTest.java` / `action-send.test.ts` | 两端契约钉子 |
