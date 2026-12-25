package com.dzc.meetingroom.tool;

import com.dzc.meetingroom.enums.MeetingRoomStatus;
import com.dzc.meetingroom.exception.MeetingRoomException;
import com.dzc.meetingroom.model.TimeSlot;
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

/** 改期当前用户的预订；房间不变，冲突时保留原预订。 */
public class RescheduleMeetingRoomBookingTool extends ToolBase {

    private final MeetingRoomService service;

    /** 例：rescheduleTool.callAsync(param) 原子校验新时间段并更新预订。 */
    public RescheduleMeetingRoomBookingTool(MeetingRoomService service) {
        super(ToolBase.builder()
                .name("reschedule_meeting_booking")
                .description("用户明确要求改期时调用。只需预订编号和新时间段，房间保持不变；"
                        + "当前用户从运行时上下文获取，新时间段冲突时不会修改原预订。")
                .inputSchema(Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "bookingId", Map.of("type", "string", "description", "预订编号"),
                                "date", Map.of("type", "string", "format", "date", "description", "新日期 yyyy-MM-dd"),
                                "startTime", Map.of("type", "string", "format", "time", "description", "新开始时间 HH:mm"),
                                "endTime", Map.of("type", "string", "format", "time", "description", "新结束时间 HH:mm")),
                        "required", List.of("bookingId", "date", "startTime", "endTime")))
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
        try {
            String userId = MeetingRoomToolSupport.userId(param);
            if (userId == null || userId.isBlank()) {
                throw new MeetingRoomException(MeetingRoomStatus.FORBIDDEN, "缺少登录用户，无法改期");
            }
            Map<String, Object> input = param.getInput();
            String bookingId = MeetingRoomToolSupport.text(input, "bookingId");
            if (bookingId == null) {
                throw MeetingRoomToolSupport.invalid("bookingId 必填");
            }
            TimeSlot slot = TimeSlot.of(MeetingRoomToolSupport.date(input, "date"),
                    MeetingRoomToolSupport.time(input, "startTime"), MeetingRoomToolSupport.time(input, "endTime"));
            if (!slot.isValid()) {
                throw MeetingRoomToolSupport.invalid("日期、开始时间和结束时间必须完整且结束晚于开始");
            }
            return Mono.just(MeetingRoomToolSupport.result(param, service.reschedule(userId, bookingId, slot)));
        } catch (MeetingRoomException e) {
            return Mono.just(MeetingRoomToolSupport.failure(param, e));
        }
    }
}
