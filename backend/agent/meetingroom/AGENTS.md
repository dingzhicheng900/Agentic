# meetingroom

在本模块改代码时按下面的路线自查。人类说明见 [README.md](README.md)，这里只写代码里看不出来的约束。

## 加字段

先确认：模型要传吗？业务要校验或使用吗？要存库吗？模型要看到吗？再确认 `Booking.matches` 要不要算进重复预订、提示词要不要提。

| 站点 | 文件 | 漏了会怎样 |
| --- | --- | --- |
| 模型入参 | 对应工具内的 `Input` record，例如 `tool/BookMeetingRoomTool.java` | 模型传了不生效，schema 不认 |
| 入参解析 | `tool/BookMeetingRoomTool.java`（复用 `MeetingRoomToolSupport`，新类型才加 helper） | 编译过，字段悄悄丢 |
| 服务请求 | `dto/request/BookRoomRequest.java` | 编译不过 |
| 实体 | `entity/Booking.java`（`create`、`matches`） | 不落库或幂等口径不对 |
| 建表 | `webagent/src/main/resources/schema.sql` | 集成测试和运行时列不存在 |
| 输出视图 | `dto/BookingView.java` 与 `from` | 编译过，模型看不到 |
| 输入/输出快照 | `tool-schemas.json`、`tool-result-schema.json` | 测试红；先确认是有意改契约再更新 |
| 提示词/评测 | `meeting-room-assistant.md`、`eval-cases.json` | 模型不知道何时填，评测不覆盖 |
| 测试 | `MeetingRoomFixture` 等（`Booking` 全参构造） | 编译或行为测试红 |

只入库、模型不可见的字段只需服务请求、实体、建表三站。输入/输出快照是模型可见契约：字段或描述变化时，先确认是有意改契约再更新快照，不要为了测试变绿直接覆盖。

字段别名（grep 按此找）：`date` ↔ `bookingDate` ↔ `booking_date`；`bookingId` ↔ `id`；`slot` ↔ `date + startTime + endTime`；`Outcome` ↔ `MeetingRoomStatus`。

## 加工具动作

新 input record → `ToolBase` → Service → Validator → `Outcome` 与 `MeetingRoomStatus` 加值 → `MeetingRoomToolResult.from` → `MeetingRoomAssistant` 注册 → prompt frontmatter `tools:` → 评测与快照。`strictAllow` 按 `spec.getTools()` 过滤：Java 注册了但 `tools:` 没加会被静默剔除。
