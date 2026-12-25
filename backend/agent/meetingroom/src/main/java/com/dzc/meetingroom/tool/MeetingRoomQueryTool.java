package com.dzc.meetingroom.tool;

import com.dzc.meetingroom.exception.MeetingRoomException;
import com.dzc.meetingroom.service.MeetingRoomService;
import com.dzc.meetingroom.support.MeetingRoomToolSupport;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionDecision;
import io.agentscope.core.tool.ToolBase;
import io.agentscope.core.tool.ToolCallParam;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/** 按用户明确给出的有序时间段查询空闲会议室。 */
public class MeetingRoomQueryTool extends ToolBase {

    private final MeetingRoomService service;

    /** 例：queryTool.callAsync(param) 依次查询首选与显式备选。 */
    public MeetingRoomQueryTool(MeetingRoomService service) {
        super(ToolBase.builder()
                .name("query_meeting_rooms")
                .description("查询指定日期和时间段内空闲且容量足够的会议室。slots 必须按用户期望的顺序传入，"
                        + "只能包含用户明确提出的时间段；工具先查第一个，有空房就停止，否则继续查显式备选。")
                .inputSchema(Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "minAttendees", Map.of(
                                        "type", "integer",
                                        "minimum", 1,
                                        "description", "最少容纳人数"),
                                "slots", Map.of(
                                        "type", "array",
                                        "minItems", 1,
                                        "description", "按首选到备选排列的时间段",
                                        "items", Map.of(
                                                "type", "object",
                                                "properties", Map.of(
                                                        "date", Map.of("type", "string", "format", "date", "description", "日期 yyyy-MM-dd"),
                                                        "startTime", Map.of("type", "string", "format", "time", "description", "开始时间 HH:mm"),
                                                        "endTime", Map.of("type", "string", "format", "time", "description", "结束时间 HH:mm")),
                                                "required", List.of("date", "startTime", "endTime")))),
                        "required", List.of("minAttendees", "slots")))
                .readOnly(true)
                .concurrencySafe(true));
        this.service = service;
    }

    @Override
    public Mono<PermissionDecision> checkPermissions(Map<String, Object> toolInput, PermissionContextState context) {
        return Mono.just(PermissionDecision.allow("会议室查询是只读操作，直接放行。"));
    }

    @Override
    public Mono<io.agentscope.core.message.ToolResultBlock> callAsync(ToolCallParam param) {
        try {
            Map<String, Object> input = param.getInput();
            Integer attendees = MeetingRoomToolSupport.integer(input, "minAttendees");
            if (attendees == null) {
                throw MeetingRoomToolSupport.invalid("minAttendees 必须是大于 0 的整数");
            }
            return Mono.just(MeetingRoomToolSupport.result(param,
                    service.query(MeetingRoomToolSupport.slots(input.get("slots")), attendees)));
        } catch (MeetingRoomException e) {
            return Mono.just(MeetingRoomToolSupport.failure(param, e));
        }
    }
}
