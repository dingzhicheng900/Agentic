package com.dzc.meetingroom.tool;

import com.dzc.meetingroom.dto.MeetingRoomToolResult;
import com.dzc.meetingroom.dto.request.CancelBookingRequest;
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

/** 取消当前用户的预订；重复取消幂等。 */
public class CancelMeetingRoomBookingTool extends ToolBase {

    private final MeetingRoomService service;

    /** 例：cancelTool.callAsync(param) 只取消 RuntimeContext 用户自己的预订。 */
    public CancelMeetingRoomBookingTool(MeetingRoomService service) {
        super(ToolBase.builder()
                .name("cancel_meeting_booking")
                .description("用户明确要求取消预订时调用。只需预订编号，当前用户从运行时上下文获取；"
                        + "不能取消其他用户的预订，重复取消返回已取消。")
                .inputSchema(Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "bookingId", Map.of("type", "string", "description", "预订编号")),
                        "required", List.of("bookingId")))
                .readOnly(false)
                .concurrencySafe(false));
        this.service = service;
    }

    @Override
    public Mono<PermissionDecision> checkPermissions(Map<String, Object> toolInput, PermissionContextState context) {
        return Mono.just(PermissionDecision.allow("用户明确要求取消时允许修改演示数据。"));
    }

    @Override
    public Mono<ToolResultBlock> callAsync(ToolCallParam param) {
        return MeetingRoomToolSupport.execute(param, () -> {
            CancelBookingRequest request = new CancelBookingRequest(
                    MeetingRoomToolSupport.requiredUser(param, "缺少登录用户，无法取消预订"),
                    MeetingRoomToolSupport.text(param.getInput(), "bookingId"));
            return MeetingRoomToolResult.from(service.cancel(request));
        });
    }
}
