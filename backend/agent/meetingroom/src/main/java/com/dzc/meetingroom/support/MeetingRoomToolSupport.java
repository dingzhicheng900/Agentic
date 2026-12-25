package com.dzc.meetingroom.support;

import com.dzc.meetingroom.dto.MeetingRoomToolResult;
import com.dzc.meetingroom.enums.MeetingRoomStatus;
import com.dzc.meetingroom.exception.MeetingRoomException;
import com.dzc.meetingroom.model.TimeSlot;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.message.ToolResultState;
import io.agentscope.core.tool.ToolCallParam;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 四个会议室工具共用的参数解析与结果转换。 */
public final class MeetingRoomToolSupport {

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    private MeetingRoomToolSupport() {
    }

    /** 例：result(param, service.query(...)) 输出统一 JSON 文本。 */
    public static ToolResultBlock result(ToolCallParam param, MeetingRoomToolResult result) {
        ToolResultState state = result.status() == MeetingRoomStatus.SOURCE_FAILURE
                ? ToolResultState.ERROR : ToolResultState.SUCCESS;
        return ToolResultBlock.builder()
                .id(param.getToolUseBlock().getId())
                .name(param.getToolUseBlock().getName())
                .state(state)
                .output(List.of(TextBlock.builder().text(JSON_MAPPER.writeValueAsString(result)).build()))
                .build();
    }

    /** 例：failure(param, exception) 把业务错误转成模型可读的结构化结果。 */
    public static ToolResultBlock failure(ToolCallParam param, MeetingRoomException exception) {
        return result(param, MeetingRoomToolResult.error(exception.getStatus(), exception.getMessage()));
    }

    public static ToolResultBlock failure(ToolCallParam param, String message) {
        return result(param, MeetingRoomToolResult.error(MeetingRoomStatus.INVALID_ARGUMENT, message));
    }

    public static MeetingRoomException invalid(String message) {
        return new MeetingRoomException(MeetingRoomStatus.INVALID_ARGUMENT, message);
    }

    public static String text(Map<String, Object> input, String key) {
        Object value = input.get(key);
        return value instanceof String s && !s.isBlank() ? s.trim() : null;
    }

    public static Integer integer(Map<String, Object> input, String key) {
        Object value = input.get(key);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Integer.valueOf(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    public static LocalDate date(Map<String, Object> input, String key) {
        String value = text(input, key);
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    public static LocalTime time(Map<String, Object> input, String key) {
        String value = text(input, key);
        if (value == null) {
            return null;
        }
        try {
            return LocalTime.parse(value);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    public static List<TimeSlot> slots(Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw invalid("slots 必须是非空数组");
        }
        List<TimeSlot> slots = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> rawSlot)) {
                throw invalid("slots 中每一项必须是对象");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> slot = (Map<String, Object>) rawSlot;
            LocalDate date = date(slot, "date");
            LocalTime start = time(slot, "startTime");
            LocalTime end = time(slot, "endTime");
            if (date == null || start == null || end == null) {
                throw invalid("每个时间段都必须包含合法的 date、startTime、endTime");
            }
            slots.add(TimeSlot.of(date, start, end));
        }
        return slots;
    }

    public static String userId(ToolCallParam param) {
        return param.getRuntimeContext() == null ? null : param.getRuntimeContext().getUserId();
    }
}
