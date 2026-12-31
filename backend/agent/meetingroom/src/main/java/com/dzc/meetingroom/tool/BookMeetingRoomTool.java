package com.dzc.meetingroom.tool;

import com.dzc.meetingroom.dto.MeetingRoomToolResult;
import com.dzc.meetingroom.dto.request.BookRoomRequest;
import com.dzc.meetingroom.service.MeetingRoomService;
import com.dzc.meetingroom.support.MeetingRoomToolSupport;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionDecision;
import io.agentscope.core.tool.ToolBase;
import io.agentscope.core.tool.ToolCallParam;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 预订指定会议室与时间段。 */
public class BookMeetingRoomTool extends ToolBase {

    private final MeetingRoomService service;

    /** 例：bookTool.callAsync(param) 从 RuntimeContext 取 userId 并创建预订。 */
    public BookMeetingRoomTool(MeetingRoomService service) {
        super(ToolBase.builder()
                .name("book_meeting_room")
                .description("用户明确要求预订时调用。校验房间容量、整个时间段是否空闲，并返回预订编号；"
                        + "当前用户从运行时上下文获取，不需要也不能传入 userId。")
                .inputSchema(Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "roomId", Map.of("type", "string", "description", "房间 ID"),
                                "date", Map.of("type", "string", "format", "date", "description", "日期 yyyy-MM-dd"),
                                "startTime", Map.of("type", "string", "format", "time", "description", "开始时间 HH:mm"),
                                "endTime", Map.of("type", "string", "format", "time", "description", "结束时间 HH:mm"),
                                "attendees", Map.of("type", "integer", "minimum", 1, "description", "参会人数")),
                        "required", List.of("roomId", "date", "startTime", "endTime", "attendees")))
                .readOnly(false)
                .concurrencySafe(false));
        this.service = service;
    }

    @Override
    public Mono<PermissionDecision> checkPermissions(Map<String, Object> toolInput, PermissionContextState context) {
        return Mono.just(PermissionDecision.allow("用户明确要求预订时允许写入演示数据。"));
    }

    @Override
    public Mono<ToolResultBlock> callAsync(ToolCallParam param) {
        return MeetingRoomToolSupport.execute(param, () -> {
            Map<String, Object> input = param.getInput();
            BookRoomRequest request = new BookRoomRequest(
                    MeetingRoomToolSupport.requiredUser(param, "缺少登录用户，无法预订"),
                    MeetingRoomToolSupport.text(input, "roomId"),
                    MeetingRoomToolSupport.slot(input),
                    MeetingRoomToolSupport.integer(input, "attendees"),
                    UUID.randomUUID().toString());
            return MeetingRoomToolResult.from(service.book(request));
        });
    }
}
