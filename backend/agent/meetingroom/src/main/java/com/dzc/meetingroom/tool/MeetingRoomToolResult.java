package com.dzc.meetingroom.tool;

import com.dzc.meetingroom.dto.BookingResult;
import com.dzc.meetingroom.dto.BookingView;
import com.dzc.meetingroom.dto.QueryAttempt;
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

    public static MeetingRoomToolResult from(List<QueryAttempt> attempts) {
        if (attempts.getLast().status() == MeetingRoomStatus.FOUND) {
            return new MeetingRoomToolResult(MeetingRoomStatus.FOUND, "查询到符合要求的空闲会议室", attempts, null);
        }
        return new MeetingRoomToolResult(MeetingRoomStatus.EMPTY, "所有已查询时间段都没有符合要求的空房", attempts, null);
    }

    public static MeetingRoomToolResult from(BookingResult result) {
        BookingView view = result.booking();
        return switch (result.outcome()) {
            case CREATED -> booking(MeetingRoomStatus.BOOKED, "预订成功", view);
            case ALREADY_BOOKED -> booking(MeetingRoomStatus.BOOKED, "该预订已存在", view);
            case CANCELED -> booking(MeetingRoomStatus.CANCELED, "预订已取消", view);
            case RESCHEDULED -> booking(MeetingRoomStatus.RESCHEDULED, "改期成功", view);
            case TIME_UNCHANGED -> booking(MeetingRoomStatus.RESCHEDULED, "预订时间未变化", view);
        };
    }

    private static MeetingRoomToolResult booking(MeetingRoomStatus status, String message, BookingView booking) {
        return new MeetingRoomToolResult(status, message, List.of(), booking);
    }

    public static MeetingRoomToolResult error(MeetingRoomStatus status, String message) {
        return new MeetingRoomToolResult(status, message, List.of(), null);
    }
}
