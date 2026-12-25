package com.dzc.meetingroom.dto;

import com.dzc.meetingroom.enums.MeetingRoomStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/** 四个会议室工具共用的结构化返回。 */
@Schema(description = "会议室工具的结构化返回")
public record MeetingRoomToolResult(

        @Schema(description = "统一业务状态：FOUND 查询有房，EMPTY 无房，BOOKED 预订成功，CANCELED 已取消，"
                + "RESCHEDULED 已改期，INVALID_ARGUMENT 参数错误，CONFLICT 时间或房间冲突，"
                + "NOT_FOUND 预订不存在，FORBIDDEN 无权操作，SOURCE_FAILURE 数据源读取失败",
                accessMode = Schema.AccessMode.READ_ONLY)
        MeetingRoomStatus status,

        @Schema(description = "面向用户和模型的结果说明", accessMode = Schema.AccessMode.READ_ONLY)
        String message,

        @Schema(description = "按实际查询顺序返回的每次尝试；非查询操作或没有查询尝试时为空列表",
                accessMode = Schema.AccessMode.READ_ONLY)
        List<QueryAttempt> attempts,

        @Schema(description = "本次操作涉及的预订详情；查询或操作失败时为 null",
                nullable = true, accessMode = Schema.AccessMode.READ_ONLY)
        BookingView booking) {

    public MeetingRoomToolResult {
        attempts = attempts == null ? List.of() : List.copyOf(attempts);
    }

    /** 例：MeetingRoomToolResult.found(attempts) 表示首选或备选已命中。 */
    public static MeetingRoomToolResult found(List<QueryAttempt> attempts) {
        return new MeetingRoomToolResult(MeetingRoomStatus.FOUND, "查询到符合要求的空闲会议室", attempts, null);
    }

    public static MeetingRoomToolResult empty(List<QueryAttempt> attempts) {
        return new MeetingRoomToolResult(MeetingRoomStatus.EMPTY, "所有已查询时间段都没有符合要求的空房", attempts, null);
    }

    public static MeetingRoomToolResult booking(MeetingRoomStatus status, String message, BookingView booking) {
        return new MeetingRoomToolResult(status, message, List.of(), booking);
    }

    public static MeetingRoomToolResult error(MeetingRoomStatus status, String message) {
        return new MeetingRoomToolResult(status, message, List.of(), null);
    }
}
