# meetingroom 待办清单

> 生成日期：2026-12-17。来源：对本模块的工程化评审（包组织、架构设计、契约一致性）。
> 评测集共 30 条，其中 25 条工具回放，5 条留待模型评测。
> 会议室模块运行 `mvn -B test -pl meetingroom`。涉及数据库读写时，运行 `mvn -B test -pl webagent -am`，其中 `MeetingRoomIntegrationTest` 覆盖真实 PostgreSQL 查询、事务和并发预订。

## P0 语义矛盾，先修（会误导后来者）

- [ ] **3. 删掉 `operationId`（待拍板）** — `entity/Booking.java`、`service/MeetingRoomService.java`、`tool/BookMeetingRoomTool.java:64`
  推荐整字段删除。决定性理由：它每次是随机 UUID、任何判断都不读它，`Booking` 注释自己说「不参与幂等判断」，
  唯一约束却按幂等键 `(userId, operationId)` 判重——现在是无信息量的死数据 + 一条数据库唯一约束。
  代价：改动面波及 `src/test/resources/meetingroom/eval-cases.json` 与 3 个测试类。
  翻转条件：要保留「哪次调用建的预订」这个审计线索——那应改存 `ToolUseBlock` 的调用 id，而不是随机 UUID。
  验收：全库 grep `operationId` 零命中；`MeetingRoomToolsTest.bookingIdempotencyKeyIsScopedBySession` 按实际语义改名或删除（它现在与 session、与幂等键都无关）。

## P1 契约与文档一致性

- [x] **4. 排序口径对齐** — `dto/QueryAttempt.java` 和 `mapper/MeetingRoomMapper.java` 均按容量升序，容量相同按房间号升序。

## P2 健壮性

- [ ] **6. 工具层未知异常兜底** — `support/MeetingRoomToolSupport.java:29`
  四个 `callAsync` 目前只 catch `MeetingRoomException`，加一层把未知 `RuntimeException` 映射成 `SOURCE_FAILURE`
  （提示词要求失败不能说成「无房」或「成功」）。
  验收：新增测试——Mapper 抛非业务异常时，工具结果状态为 `SOURCE_FAILURE`。

- [ ] **7. `MeetingRoomException` 支持 cause** — `exception/MeetingRoomException.java`
  增加 `(status, message, cause)` 构造器，转换存储异常时保留原始原因。

- [ ] **8. `integer()` 不再静默截断小数** — `support/MeetingRoomToolSupport.java:58`
  浮点带小数时返回 null（走「必须是整数」错误），`6.0` 仍接受。
  验收：新增测试 `minAttendees: 6.7` → `INVALID_ARGUMENT`。

## P3 去重与结构（可延后）

- [ ] **9. 提取 `requiredUser(param)` 与 `slot(input)` 到 support**
  消除三处逐字重复的登录用户校验（`tool/BookMeetingRoomTool.java:52`、`tool/CancelMeetingRoomBookingTool.java:46`、`tool/RescheduleMeetingRoomBookingTool.java:50`）和两处时间段解析。
  验收：三个工具内不再出现 `getRuntimeContext()` 与 `TimeSlot.of(...)`。

- [ ] **10. 补 `meetingroom/README.md`**
  写三件事：Service 直接调用 Mapper，预订和改期在事务内按房间加锁、`MeetingRoomStatus` 的两个维度（结果态 vs 错误类）、评测集怎么加条目。
  依据：根 `AGENTS.md` 约定细节放各目录自己的文档，目前本目录只有 pom 与源码。

## 明确不做

- **幂等重复与首次成功的可判定性**（重复预订仍返回 `BOOKED`、重复取消仍返回 `CANCELED`、改期时间未变仍返回 `RESCHEDULED`）：
  不做。当前只有提示词驱动的模型一个消费者，读 message 足够；加 `alreadyExisted` 字段是给未来需求预留，等出现第二个消费者再说。
- **service 返回工具 DTO**（`MeetingRoomService` 直接返回 `MeetingRoomToolResult`）、**包结构重整**（`support` 挪到 `tool/support`）、
  **状态枚举拆成结果态与错误类两个**：等模块长大或出现第二个消费者再动，现在改动是纯成本。
