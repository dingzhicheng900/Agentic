# meetingroom 待办清单

> 生成日期：2026-12-17。来源：对本模块的工程化评审（包组织、架构设计、契约一致性）。
> 评测集共 30 条，其中 25 条工具回放，5 条留待模型评测。
> 会议室模块运行 `mvn -B test -pl meetingroom`。涉及数据库读写时，运行 `mvn -B test -pl webagent -am`，其中 `MeetingRoomIntegrationTest` 覆盖真实 PostgreSQL 查询、事务和并发预订。

## P0 语义矛盾，先修（会误导后来者）

- [ ] **3. 删掉 `operationId`（待拍板）** — `entity/Booking.java`、`dto/request/BookRoomRequest.java`、`tool/BookMeetingRoomTool.java`
  推荐整字段删除。决定性理由：它每次是随机 UUID、任何判断都不读它，`Booking` 注释自己说「不参与幂等判断」，
  唯一约束却按幂等键 `(userId, operationId)` 判重——现在是无信息量的死数据 + 一条数据库唯一约束。
  代价：改动面波及 `src/test/resources/meetingroom/eval-cases.json` 与 3 个测试类。
  翻转条件：要保留「哪次调用建的预订」这个审计线索——那应改存 `ToolUseBlock` 的调用 id，而不是随机 UUID。
  验收：全库 grep `operationId` 零命中；`MeetingRoomToolsTest.bookingIdempotencyKeyIsScopedBySession` 按实际语义改名或删除（它现在与 session、与幂等键都无关）。

## P1 契约与文档一致性

- [x] **4. 排序口径对齐** — `dto/QueryAttempt.java` 和 `mapper/MeetingRoomMapper.java` 均按容量升序，容量相同按房间号升序。

## P2 健壮性

- [ ] **6. 确定其他运行时异常的处理方式** — `tool/MeetingRoomToolSupport.java`
  工具已统一处理参数校验、业务异常、Spring 数据访问和事务异常。后两类返回 `SOURCE_FAILURE`，其余运行时异常仍由框架处理。

- [ ] **7. `MeetingRoomException` 支持 cause** — `exception/MeetingRoomException.java`
  增加 `(status, message, cause)` 构造器，转换存储异常时保留原始原因。

- [x] **8. 人数解析保留整数语义** — `tool/MeetingRoomToolSupport.java`
  `6.0` 仍可用，`6.7` 和超出 int 范围的数值返回 `INVALID_ARGUMENT`。

## P3 去重与结构（可延后）

- [x] **9. 登录用户与时段解析移到 MeetingRoomToolSupport**
  三个写工具共用 `requiredUser`，所有时段都经 `slot` 解析，起止时间关系由 `TimeSlot` 的校验约束检查。

- [ ] **10. 补 `meetingroom/README.md`**
  写三件事：Service 直接调用 Mapper，预订和改期在事务内按房间加锁、`MeetingRoomStatus` 的两个维度（结果态 vs 错误类）、评测集怎么加条目。
  依据：根 `AGENTS.md` 约定细节放各目录自己的文档，目前本目录只有 pom 与源码。

## 已确定的职责划分

- `MeetingRoomService` 接收请求对象，返回 `List<QueryAttempt>` 或 `BookingResult`。通过 Spring 注入的服务调用，保证方法校验和写事务生效。
- `BookingValidator` 基于传入的房间、预订和重叠记录判断业务规则，数据查询和行锁由 Service 调用 Mapper 完成。
- 工具层使用 `MeetingRoomToolResult.from` 映射结果。重复预订仍返回 `BOOKED`，重复取消返回 `CANCELED`，改期时间未变返回 `RESCHEDULED`。
- `MeetingRoomToolSupport` 放在 `tool` 包，与它唯一的调用方（四个工具）同包，不再保留单独的 `support` 包；保留统一的 `MeetingRoomStatus` 枚举。
