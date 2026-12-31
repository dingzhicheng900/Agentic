package com.dzc.meetingroom.support;

import com.dzc.meetingroom.dto.MeetingRoomToolResult;
import com.dzc.meetingroom.dto.TimeSlot;
import com.dzc.meetingroom.enums.MeetingRoomStatus;
import com.dzc.meetingroom.exception.MeetingRoomException;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.message.ToolResultState;
import io.agentscope.core.tool.ToolCallParam;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** 四个会议室工具共用的参数解析与结果转换。 */
@Slf4j
public final class MeetingRoomToolSupport {

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    private MeetingRoomToolSupport() {
    }

    public static Mono<ToolResultBlock> execute(ToolCallParam param, Supplier<MeetingRoomToolResult> action) {
        MeetingRoomToolResult result;
        try {
            result = action.get();
        } catch (ConstraintViolationException e) {
            String message = e.getConstraintViolations().stream()
                    .map(ConstraintViolation::getMessage).sorted().findFirst().orElse("请求参数不合法");
            result = MeetingRoomToolResult.error(MeetingRoomStatus.INVALID_ARGUMENT, message);
        } catch (MeetingRoomException e) {
            result = MeetingRoomToolResult.error(e.getStatus(), e.getMessage());
        } catch (DataAccessException | TransactionException e) {
            log.error("会议室数据访问失败", e);
            result = MeetingRoomToolResult.error(MeetingRoomStatus.SOURCE_FAILURE, "会议室数据暂时不可用");
        }
        return Mono.just(toBlock(param, result));
    }

    private static ToolResultBlock toBlock(ToolCallParam param, MeetingRoomToolResult result) {
        ToolResultState state = result.status() == MeetingRoomStatus.SOURCE_FAILURE
                ? ToolResultState.ERROR : ToolResultState.SUCCESS;
        return ToolResultBlock.builder()
                .id(param.getToolUseBlock().getId())
                .name(param.getToolUseBlock().getName())
                .state(state)
                .output(List.of(TextBlock.builder().text(JSON_MAPPER.writeValueAsString(result)).build()))
                .build();
    }

    public static String requiredUser(ToolCallParam param, String missingUserMessage) {
        String userId = param.getRuntimeContext() == null ? null : param.getRuntimeContext().getUserId();
        if (userId == null || userId.isBlank()) {
            throw new MeetingRoomException(MeetingRoomStatus.FORBIDDEN, missingUserMessage);
        }
        return userId;
    }

    private static MeetingRoomException invalid(String message) {
        return new MeetingRoomException(MeetingRoomStatus.INVALID_ARGUMENT, message);
    }

    public static String text(Map<?, ?> input, String key) {
        Object value = input.get(key);
        return value instanceof String s && !s.isBlank() ? s.trim() : null;
    }

    public static Integer integer(Map<String, ?> input, String key) {
        Object value = input.get(key);
        try {
            if (value instanceof Number number) {
                return new BigDecimal(number.toString()).intValueExact();
            }
            if (value instanceof String text) {
                return Integer.valueOf(text.trim());
            }
        } catch (ArithmeticException | NumberFormatException e) {
            throw invalid("人数必须是大于 0 的整数");
        }
        return null;
    }

    public static TimeSlot slot(Map<?, ?> input) {
        try {
            return TimeSlot.of(LocalDate.parse(requiredText(input, "date")),
                    LocalTime.parse(requiredText(input, "startTime")),
                    LocalTime.parse(requiredText(input, "endTime")));
        } catch (DateTimeParseException e) {
            throw invalid("日期或时间格式不正确");
        }
    }

    private static String requiredText(Map<?, ?> input, String key) {
        String value = text(input, key);
        if (value == null) {
            throw invalid("每个时间段都必须包含合法的 date、startTime、endTime");
        }
        return value;
    }

    public static List<TimeSlot> slots(Object raw) {
        if (!(raw instanceof List<?> list)) {
            throw invalid("slots 必须是数组");
        }
        List<TimeSlot> slots = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> rawSlot)) {
                throw invalid("slots 中每一项必须是对象");
            }
            slots.add(slot(rawSlot));
        }
        return slots;
    }
}
