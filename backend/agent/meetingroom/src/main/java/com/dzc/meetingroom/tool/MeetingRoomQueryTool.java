package com.dzc.meetingroom.tool;

import com.dzc.meetingroom.dto.request.QueryRoomRequest;
import com.dzc.meetingroom.service.MeetingRoomService;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionDecision;
import io.agentscope.core.tool.ToolBase;
import io.agentscope.core.tool.ToolCallParam;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import static com.dzc.meetingroom.tool.MeetingRoomToolSupport.execute;
import static com.dzc.meetingroom.tool.MeetingRoomToolSupport.integer;
import static com.dzc.meetingroom.tool.MeetingRoomToolSupport.slots;

/** 按用户明确给出的有序时间段查询空闲会议室。 */
public class MeetingRoomQueryTool extends ToolBase {

    private final MeetingRoomService service;

    private record Input(
            @NotNull @Min(1) @Schema(description = "最少容纳人数") Integer minAttendees,
            @NotEmpty @Schema(description = "按首选到备选排列的时间段") List<Slot> slots) {
    }

    private record Slot(
            @NotNull @Schema(description = "日期 yyyy-MM-dd") LocalDate date,
            @NotNull @Schema(description = "开始时间 HH:mm") LocalTime startTime,
            @NotNull @Schema(description = "结束时间 HH:mm") LocalTime endTime) {
    }

    public MeetingRoomQueryTool(MeetingRoomService service) {
        super(ToolBase.builder()
                .name("query_meeting_rooms")
                .description("查询指定日期和时间段内空闲且容量足够的会议室。slots 必须按用户期望的顺序传入，"
                        + "只能包含用户明确提出的时间段；工具先查第一个，有空房就停止，否则继续查显式备选。")
                .inputSchema(ToolSchemas.of(Input.class))
                .readOnly(true)
                .concurrencySafe(true));
        this.service = service;
    }

    @Override
    public Mono<PermissionDecision> checkPermissions(Map<String, Object> toolInput, PermissionContextState context) {
        return Mono.just(PermissionDecision.allow("会议室查询是只读操作，直接放行。"));
    }

    @Override
    public Mono<ToolResultBlock> callAsync(ToolCallParam param) {
        return execute(param, () -> {
            Map<String, Object> input = param.getInput();
            QueryRoomRequest request = new QueryRoomRequest(
                    slots(input.get("slots")),
                    integer(input, "minAttendees"));
            return MeetingRoomToolResult.from(service.query(request));
        });
    }
}
