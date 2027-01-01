# meetingroom

- **改入参**：工具内的 `Input` 只生成 Schema。同步修改 `callAsync` 的手动解析和对应的 Request。写操作的 `userId` 只从运行时上下文获取。
- **改预订字段**：检查 `Booking.create` 和 `Booking.matches`，明确新字段是否影响重复预订判断。持久化字段同步检查 `webagent/src/main/resources/schema.sql`，模型可见字段检查 `BookingView.from`。
- **加工具**：在 WebAgent 的 `MeetingRoomAssistant` 注册，并加入 `prompts/subagents/meeting-room-assistant.md` 的 `tools` 列表。已有工作区不会自动覆盖该文件，需同步白名单并重建子助手。
- **改契约**：在 `MeetingRoomToolsTest` 核对 Schema 和实际返回的 JSON。确认变更符合预期后再更新快照，按需补充 `eval-cases.json`。
