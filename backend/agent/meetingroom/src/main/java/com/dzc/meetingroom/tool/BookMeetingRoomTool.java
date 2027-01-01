package com.dzc.meetingroom.tool;

import com.dzc.meetingroom.dto.request.BookRoomRequest;
import com.dzc.meetingroom.service.MeetingRoomService;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionDecision;
import io.agentscope.core.tool.ToolBase;
import io.agentscope.core.tool.ToolCallParam;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Map;

import static com.dzc.meetingroom.tool.MeetingRoomToolSupport.execute;
import static com.dzc.meetingroom.tool.MeetingRoomToolSupport.integer;
import static com.dzc.meetingroom.tool.MeetingRoomToolSupport.requiredUser;
import static com.dzc.meetingroom.tool.MeetingRoomToolSupport.slot;
import static com.dzc.meetingroom.tool.MeetingRoomToolSupport.text;

/** 预订指定会议室与时间段。 */
public class BookMeetingRoomTool extends ToolBase {

    private final MeetingRoomService service;

    private record Input(
            @NotNull @Schema(description = "房间 ID") String roomId,
            @NotNull @Schema(description = "日期 yyyy-MM-dd") LocalDate date,
            @NotNull @Schema(description = "开始时间 HH:mm") LocalTime startTime,
            @NotNull @Schema(description = "结束时间 HH:mm") LocalTime endTime,
            @NotNull @Min(1) @Schema(description = "参会人数") Integer attendees) {
    }

    public BookMeetingRoomTool(MeetingRoomService service) {
        super(ToolBase.builder()
                .name("book_meeting_room")
                .description("用户明确要求预订时调用。校验房间容量、整个时间段是否空闲，并返回预订编号；"
                        + "当前用户从运行时上下文获取，不需要也不能传入 userId。")
                .inputSchema(ToolSchemas.of(Input.class))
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
        return execute(param, () -> {
            Map<String, Object> input = param.getInput();
            BookRoomRequest request = new BookRoomRequest(
                    requiredUser(param, "缺少登录用户，无法预订"),
                    text(input, "roomId"),
                    slot(input),
                    integer(input, "attendees"));
            return MeetingRoomToolResult.from(service.book(request));
        });
    }
}
