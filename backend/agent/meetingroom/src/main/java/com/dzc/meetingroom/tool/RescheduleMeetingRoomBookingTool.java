package com.dzc.meetingroom.tool;

import com.dzc.meetingroom.dto.MeetingRoomToolResult;
import com.dzc.meetingroom.dto.request.RescheduleBookingRequest;
import com.dzc.meetingroom.service.MeetingRoomService;
import com.dzc.meetingroom.support.MeetingRoomToolSupport;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionDecision;
import io.agentscope.core.tool.ToolBase;
import io.agentscope.core.tool.ToolCallParam;
import reactor.core.publisher.Mono;

import java.util.Map;

/** 改期当前用户的预订；房间不变，冲突时保留原预订。 */
public class RescheduleMeetingRoomBookingTool extends ToolBase {

    private final MeetingRoomService service;

    /** 例：rescheduleTool.callAsync(param) 原子校验新时间段并更新预订。 */
    public RescheduleMeetingRoomBookingTool(MeetingRoomService service) {
        super(ToolBase.builder()
                .name("reschedule_meeting_booking")
                .description("用户明确要求改期时调用。只需预订编号和新时间段，房间保持不变；"
                        + "当前用户从运行时上下文获取，新时间段冲突时不会修改原预订。")
                .inputSchema(ToolSchemas.of(MeetingRoomInputs.Reschedule.class))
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
        return MeetingRoomToolSupport.execute(param, () -> {
            Map<String, Object> input = param.getInput();
            RescheduleBookingRequest request = new RescheduleBookingRequest(
                    MeetingRoomToolSupport.requiredUser(param, "缺少登录用户，无法改期"),
                    MeetingRoomToolSupport.text(input, "bookingId"),
                    MeetingRoomToolSupport.slot(input));
            return MeetingRoomToolResult.from(service.reschedule(request));
        });
    }
}
