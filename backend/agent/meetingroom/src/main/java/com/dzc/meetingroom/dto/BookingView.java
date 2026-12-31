package com.dzc.meetingroom.dto;

import com.dzc.meetingroom.entity.Booking;
import com.dzc.meetingroom.entity.MeetingRoom;
import com.dzc.meetingroom.enums.BookingStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.time.LocalTime;

/** 返回给模型的预订视图。 */
@Schema(description = "返回给模型的预订详情")
public record BookingView(

        @Schema(description = "预订 id", accessMode = Schema.AccessMode.READ_ONLY)
        String bookingId,

        @Schema(description = "会议室 id", accessMode = Schema.AccessMode.READ_ONLY)
        String roomId,

        @Schema(description = "会议室编号", example = "302", accessMode = Schema.AccessMode.READ_ONLY)
        String roomNumber,

        @Schema(description = "会议室可容纳人数", example = "8", accessMode = Schema.AccessMode.READ_ONLY)
        int capacity,

        @Schema(description = "预订日期，ISO 本地日期格式", example = "2026-12-17",
                accessMode = Schema.AccessMode.READ_ONLY)
        LocalDate date,

        @Schema(description = "预订开始时间，ISO 本地时间格式", example = "14:00:00",
                accessMode = Schema.AccessMode.READ_ONLY)
        LocalTime startTime,

        @Schema(description = "预订结束时间，ISO 本地时间格式", example = "15:00:00",
                accessMode = Schema.AccessMode.READ_ONLY)
        LocalTime endTime,

        @Schema(description = "参会人数", example = "6", accessMode = Schema.AccessMode.READ_ONLY)
        int attendees,

        @Schema(description = "预订状态：ACTIVE 有效，CANCELED 已取消",
                allowableValues = {"ACTIVE", "CANCELED"}, accessMode = Schema.AccessMode.READ_ONLY)
        BookingStatus status) {

    public static BookingView from(MeetingRoom room, Booking booking) {
        return new BookingView(booking.getId(), room.getId(), room.getRoomNumber(), room.getCapacity(),
                booking.getBookingDate(), booking.getStartTime(), booking.getEndTime(),
                booking.getAttendees(), booking.getStatus());
    }
}
