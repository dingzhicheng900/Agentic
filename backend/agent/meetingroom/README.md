# meetingroom

会议室子 agent 的业务模块：提供会议室查询、预订、取消、改期的确定性业务逻辑和四个 AgentScope 工具。模块不单独启动，由 [webagent](../webagent) 装配：`AgentConfig` 创建 `MeetingRoomService`，`MeetingRoomAssistant` 注册四个工具。表结构和种子房间在 [webagent 的 schema.sql](../webagent/src/main/resources/schema.sql)。

## 包与职责

| 包 | 职责 |
| --- | --- |
| `tool` | 模型可见契约：`MeetingRoomInputs`（入参 record 与 schema 注解）、四个 `ToolBase` 实现、`ToolSchemas`、`MeetingRoomToolSupport`（解析与异常映射）、`MeetingRoomToolResult`（结构化返回） |
| `service` | `MeetingRoomService` 按请求顺序查询，在事务内协调写入；`BookingValidator` 只判断业务规则，数据读取和行锁由 Service 调用 Mapper |
| `mapper` | MyBatis-Flex Mapper 与查询规则；`BookingMapper.activeOverlap` 是空房查询和冲突检查共用的重叠条件 |
| `entity` | 表实体 `Booking`、`MeetingRoom`，字段与 `schema.sql` 逐字同步，状态变更行为在实体上 |
| `dto` / `dto.request` | 服务入参（带 `userId` 与 jakarta 校验）和模型可见视图（`BookingView`、`RoomView`、`QueryAttempt`、`TimeSlot`） |
| `enums` | `BookingStatus`（持久化状态）与 `MeetingRoomStatus`（工具对外状态） |
| `template` / `exception` | 固定文案模板与可预期业务异常 |

## 事务与锁

- `book`、`reschedule` 在 `@Transactional` 内先 `MeetingRoomMapper.lockById` 锁房间行，再查重叠预订；即使房间还没有任何预订，也能通过房间行串行执行冲突检查和写入。`cancel` 用 `BookingMapper.lockById` 锁预订行。
- 重复预订按有效重叠记录判断：同用户、同房间、同人数、同时间段返回 `ALREADY_BOOKED`；取消后同时间段可再次预订为新记录。
- 时间段是半开区间 `[startTime, endTime)`；`BookingMapper.activeOverlap` 只匹配 `ACTIVE` 且日期相同、时间重叠的记录。
- 服务直接调用 Mapper，没有 Repository 层。

## MeetingRoomStatus 的两个维度

- 结果态：`FOUND`、`EMPTY`、`BOOKED`、`CANCELED`、`RESCHEDULED`。查询有房与无房必须区分；重复预订仍返回 `BOOKED`，重复取消返回 `CANCELED`，改期时间未变返回 `RESCHEDULED`。
- 错误类：`INVALID_ARGUMENT`、`CONFLICT`、`NOT_FOUND`、`FORBIDDEN`、`SOURCE_FAILURE`。`MeetingRoomException` 携带状态；`MeetingRoomToolSupport.execute` 统一把参数校验失败、业务异常、Spring 数据访问与事务异常转成结构化结果。数据源失败用 `ToolResultState.ERROR`，其余为 `SUCCESS`，不把查询失败说成无房。

## 改动路线

改一个字段前先回答四个问题：模型要传吗？业务要校验或使用吗？要存库吗？模型要看到吗？再确认两个语义点：`Booking.matches` 要不要把它算进重复预订判定；提示词要不要提它。站点由答案决定，不是固定 5 处。

以给预订加一个模型可见字段为例：

| # | 站点 | 文件 | 何时必改 | 漏了会怎样 |
| --- | --- | --- | --- | --- |
| 1 | 模型入参 | `tool/MeetingRoomInputs.java` 的 `Book` | 模型可传 | 模型传了不生效，schema 不认 |
| 2 | 入参解析 | `tool/BookMeetingRoomTool.java` 组装 `BookRoomRequest` | 模型可传；复用 `MeetingRoomToolSupport` 的 `text`/`integer`/`slot`，新类型才加 helper | 编译过，字段悄悄丢 |
| 3 | 服务请求 | `dto/request/BookRoomRequest.java` | 必改 | 编译不过 |
| 4 | 实体 | `entity/Booking.java` 字段与 `@Column`，`create`、`matches` | 必改 | 不落库，或幂等口径不对 |
| 5 | 建表 | `webagent/src/main/resources/schema.sql` | 必改 | 集成测试和运行时列不存在 |
| 6 | 输出视图 | `dto/BookingView.java` 与 `from` | 模型可见 | 编译过，模型看不到 |
| 7 | 输入快照 | `src/test/resources/meetingroom/tool-schemas.json` | 模型可见 | 测试红（`inputSchemasMatchPublishedToolContracts`），提醒契约变更 |
| 8 | 输出快照 | `src/test/resources/meetingroom/tool-result-schema.json` | 模型可见 | 测试红（`outputSchemaMatchesPublishedResultContract`） |
| 9 | 提示词与评测 | `src/main/resources/prompts/subagents/meeting-room-assistant.md`、`src/test/resources/meetingroom/eval-cases.json` | 需要模型知道或补充覆盖 | 模型不知道何时填，评测不覆盖 |
| 10 | 测试 | `MeetingRoomFixture`、`MeetingRoomServiceTest`、`MeetingRoomToolsTest`（`Booking` 全参构造） | 条件 | 编译或行为测试红 |

只入库、模型不可见的字段只碰 3、4、5 三站；模型可见才碰 6、7、8。两份快照都用 victools 从 record 生成，字段或描述变化时先确认是有意改契约，再更新快照，不要为了变绿直接覆盖。

字段别名（grep 时按别名表找）：`date` ↔ `bookingDate` ↔ `booking_date`；`bookingId` ↔ `id`；`slot` ↔ `date` + `startTime` + `endTime`；`BookingView.status` ↔ `Booking.status`；`BookingResult.Outcome` ↔ `MeetingRoomStatus`。

### 加一个工具动作

比加字段更长：`MeetingRoomInputs` 新 record → 新 `ToolBase` 实现 → `MeetingRoomService` 方法 → `BookingValidator` 规则 → `BookingResult.Outcome` 加值 → `MeetingRoomToolResult.from` 映射 → `MeetingRoomStatus` 加值 → [webagent 的 MeetingRoomAssistant](../webagent/src/main/java/com/dzc/webagent/config/MeetingRoomAssistant.java) 注册工具 → `src/main/resources/prompts/subagents/meeting-room-assistant.md` frontmatter 的 `tools:` 名单 → `src/test/resources/meetingroom/eval-cases.json` → 两份快照。

注意 `MeetingRoomAssistant` 用 `spec.getTools()::contains` 做 `strictAllow` 过滤：Java 注册了但 frontmatter `tools:` 没加，工具会被静默剔除，模型看不到。`Outcome` 是内部结果，`MeetingRoomStatus` 是模型可见状态，必须一起加。

## 评测集

`src/test/resources/meetingroom/eval-cases.json` 是冻结的 30 条样本，其中 5 条 `tool` 为 `null`，表示留待模型评测（测试断言 `deferredModelEval == 5`，调整这个数要同步改测试）。工具回放条目字段：

- `id`、`utterance`：唯一 id 与用户原话。
- `tool`：四个工具名之一或 `null`。
- `setupBookings`：可选，预置预订；`rooms` 可选，缺省用 `MeetingRoomFixture.defaultRooms()`。
- `input`：工具入参（含 `userId`，由测试移到 RuntimeContext）。
- `expectedStatus`：必须是 `MeetingRoomStatus` 名称。
- `expectedAttempts`、`expectedRoomNumbers`、`expectedBookingCount`：查询次数、房间号顺序、预订数量断言。
- `repeat`：可选，重复执行并断言状态与 `booking` 相同。

运行 `mvn -B test -pl meetingroom` 后报告写在 `target/meetingroom-eval-report.txt`。

## 构建与测试

在 `backend/agent` 目录执行：

```powershell
mvn -B test -pl meetingroom
mvn -B test -pl webagent -am
```

第二条覆盖真实 PostgreSQL 查询、事务和并发预订（`MeetingRoomIntegrationTest`），需要 PostgreSQL 和 `WEBAGENT_TEST_DATABASE_PASSWORD`，测试每次创建独立随机 schema。
