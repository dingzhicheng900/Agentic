# meetingroom 待办清单

> 生成日期：2026-12-17。来源：对本模块的工程化评审（包组织、架构设计、契约一致性）。
> 基线：`mvn -B test -pl meetingroom` 35 个测试全绿；评测集 30 条（25 条工具回放 + 5 条延后模型评测）。
> 统一验收口径：改完跑 `mvn -B test -pl meetingroom`；涉及存储语义的额外确认 `JsonFileMeetingRoomRepositoryTest` 仍覆盖。

## P0 语义矛盾，先修（会误导后来者）

- [ ] **1. `Update` 落盘语义显式化** — `repository/MeetingRoomRepository.java:14`
  给 `Update` 加 `boolean changed` 字段，`changed(...)` 置 true、`unchanged(...)` 置 false；
  `repository/JsonFileMeetingRoomRepository.java:65` 改判 `update.changed()` 而非 `update.data() != current` 引用比较。
  现状问题：两个工厂方法实现完全相同，名字承诺的语义不存在——传同一快照给 `changed` 会静默不写。
  验收：新增测试——`Update.changed(同一快照, result)` 断言文件被重写；`unchanged` 断言不重写。

- [ ] **2. `MeetingRoomData` 判空，修错误文案** — `repository/MeetingRoomData.java:11`
  `List.copyOf` 前判空（null → `List.of()`），让 `JsonFileMeetingRoomRepository.validate()` 的 null 分支真正可达。
  现状问题：`{"version":1,"bookings":[]}` 会在紧凑构造器里先 NPE，被 `load()` 的 `catch (RuntimeException)` 兜住并改写成「不是合法 JSON」（已实测）。
  验收：同一输入报「版本或结构不正确」。

- [ ] **3. 删掉 `operationId`（待拍板）** — `model/Booking.java:39`、`service/MeetingRoomService.java:63`、`tool/BookMeetingRoomTool.java:64`、`repository/JsonFileMeetingRoomRepository.java:112`
  推荐整字段删除。决定性理由：它每次是随机 UUID、任何判断都不读它，`Booking` 注释自己说「不参与幂等判断」，
  唯一约束却按幂等键 `(userId, operationId)` 判重——现在是无信息量的死数据 + 一条会拒启动的约束。
  代价：改动面波及 `src/test/resources/meetingroom/eval-cases.json` 与 3 个测试类。
  翻转条件：要保留「哪次调用建的预订」这个审计线索——那应改存 `ToolUseBlock` 的调用 id，而不是随机 UUID。
  验收：全库 grep `operationId` 零命中；`MeetingRoomToolsTest.bookingIdempotencyKeyIsScopedBySession` 按实际语义改名或删除（它现在与 session、与幂等键都无关）。

## P1 契约与文档一致性

- [ ] **4. 排序口径对齐** — `dto/QueryAttempt.java:20` 与 `service/MeetingRoomService.java:50`
  文档写「按房间号升序」，实现是容量优先、容量相同再按房间号。推荐改文档：容量优先是业务想要的（最小够用的房间），且有测试守着。
  验收：注释改为「按容量升序，容量相同按房间号升序」。

- [ ] **5. 端口注释写明「整快照 mock，不是通用仓储」** — `repository/MeetingRoomRepository.java:6`
  说明 `update(Function)` 是整快照读改写、冲突判定在 service 内存完成、换数据库要重写签名。
  验收：注释存在，不需要改代码。

## P2 健壮性

- [ ] **6. 工具层未知异常兜底** — `support/MeetingRoomToolSupport.java:29`
  四个 `callAsync` 目前只 catch `MeetingRoomException`，加一层把未知 `RuntimeException` 映射成 `SOURCE_FAILURE`
  （提示词要求失败不能说成「无房」或「成功」）。
  验收：新增测试——仓储抛非业务异常时，工具结果状态为 `SOURCE_FAILURE`。

- [ ] **7. `MeetingRoomException` 支持 cause** — `exception/MeetingRoomException.java:10`
  加 `(status, message, cause)` 构造器；`JsonFileMeetingRoomRepository.sourceFailure` 传入 `IOException` 而不是拼字符串。
  验收：读文件失败时 `getCause()` 非空。

- [ ] **8. `integer()` 不再静默截断小数** — `support/MeetingRoomToolSupport.java:58`
  浮点带小数时返回 null（走「必须是整数」错误），`6.0` 仍接受。
  验收：新增测试 `minAttendees: 6.7` → `INVALID_ARGUMENT`。

## P3 去重与结构（可延后）

- [ ] **9. 提取 `requiredUser(param)` 与 `slot(input)` 到 support**
  消除三处逐字重复的登录用户校验（`tool/BookMeetingRoomTool.java:52`、`tool/CancelMeetingRoomBookingTool.java:46`、`tool/RescheduleMeetingRoomBookingTool.java:50`）和两处时间段解析。
  验收：三个工具内不再出现 `getRuntimeContext()` 与 `TimeSlot.of(...)`。

- [ ] **10. 补 `meetingroom/README.md`**
  写三件事：端口是整快照 mock、`MeetingRoomStatus` 的两个维度（结果态 vs 错误类）、评测集怎么加条目。
  依据：根 `AGENTS.md` 约定细节放各目录自己的文档，目前本目录只有 pom 与源码。

## 明确不做

- **幂等重复与首次成功的可判定性**（重复预订仍返回 `BOOKED`、重复取消仍返回 `CANCELED`、改期时间未变仍返回 `RESCHEDULED`）：
  不做。当前只有提示词驱动的模型一个消费者，读 message 足够；加 `alreadyExisted` 字段是给未来需求预留，等出现第二个消费者再说。
- **service 返回工具 DTO**（`MeetingRoomService` 直接返回 `MeetingRoomToolResult`）、**包结构重整**（`support` 挪到 `tool/support`）、
  **状态枚举拆成结果态与错误类两个**：等模块长大或出现第二个消费者再动，现在改动是纯成本。
