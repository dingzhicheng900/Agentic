package com.dzc.meetingroom.tool;

import com.dzc.meetingroom.dto.request.RescheduleBookingRequest;
import com.dzc.meetingroom.service.MeetingRoomService;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionDecision;
import io.agentscope.core.tool.ToolBase;
import io.agentscope.core.tool.ToolCallParam;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Map;

import static com.dzc.meetingroom.tool.MeetingRoomToolSupport.execute;
import static com.dzc.meetingroom.tool.MeetingRoomToolSupport.requiredUser;
import static com.dzc.meetingroom.tool.MeetingRoomToolSupport.slot;
import static com.dzc.meetingroom.tool.MeetingRoomToolSupport.text;

/** 改期当前用户的预订；房间不变，冲突时保留原预订。 */
public class RescheduleMeetingRoomBookingTool extends ToolBase {

    private final MeetingRoomService service;

    private record Input(
            @NotNull @Schema(description = "预订编号") String bookingId,
            @NotNull @Schema(description = "新日期 yyyy-MM-dd") LocalDate date,
            @NotNull @Schema(description = "新开始时间 HH:mm") LocalTime startTime,
            @NotNull @Schema(description = "新结束时间 HH:mm") LocalTime endTime) {
    }

    public RescheduleMeetingRoomBookingTool(MeetingRoomService service) {
        super(ToolBase.builder()
                .name("reschedule_meeting_booking")
                .description("用户明确要求改期时调用。只需预订编号和新时间段，房间保持不变；"
                        + "当前用户从运行时上下文获取，新时间段冲突时不会修改原预订。")
                .inputSchema(ToolSchemas.of(Input.class))
                .readOnly(false)
                .concurrencySafe(false));
        this.service = service;
    }

    @Override
    public Mono<PermissionDecision> checkPermissions(Map<String, Object> toolInput, PermissionContextState context) {
        return Mono.just(PermissionDecision.allow("用户明确要求改期时允许修改演示数据。"));
    }

    @Override
    public Mono<ToolResultBlock> callAsync(ToolCallParam param) {
        return execute(param, () -> {
            Map<String, Object> input = param.getInput();
            RescheduleBookingRequest request = new RescheduleBookingRequest(
                    requiredUser(param, "缺少登录用户，无法改期"),
                    text(input, "bookingId"),
                    slot(input));
            return MeetingRoomToolResult.from(service.reschedule(request));
        });
    }
}
