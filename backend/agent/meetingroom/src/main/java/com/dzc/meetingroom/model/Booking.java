package com.dzc.meetingroom.model;

import com.dzc.meetingroom.enums.BookingStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

/** 一条预订记录；operationId 仅用于审计，幂等由有效预订的业务唯一条件保证。 */
@Schema(description = "会议室预订记录")
public record Booking(

        @Schema(description = "预订 id", example = "booking-1")
        String id,

        @Schema(description = "预订所属用户 id", example = "user-1")
        String userId,

        @Schema(description = "会议室 id", example = "room-302")
        String roomId,

        @Schema(description = "预订日期，ISO 本地日期格式", example = "2026-12-17")
        LocalDate date,

        @Schema(description = "预订开始时间，ISO 本地时间格式", example = "14:00:00")
        LocalTime startTime,

        @Schema(description = "预订结束时间，ISO 本地时间格式；必须晚于开始时间", example = "15:00:00")
        LocalTime endTime,

        @Schema(description = "参会人数", minimum = "1", example = "6")
        int attendees,

        @Schema(description = "预订状态：ACTIVE 有效，CANCELED 已取消",
                allowableValues = {"ACTIVE", "CANCELED"})
        BookingStatus status,

        @Schema(description = "本次业务操作 id，仅用于审计，不参与幂等判断", example = "operation-1")
        String operationId,

        @Schema(description = "创建时间，UTC 时间戳", example = "2026-12-16T08:00:00Z")
        Instant createdAt,

        @Schema(description = "最后更新时间，UTC 时间戳", example = "2026-12-16T08:00:00Z")
        Instant updatedAt) {
}
