package com.dzc.meetingroom.tool;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** 仅声明模型可传入的字段。用户身份由工具执行时从运行时上下文补齐。 */
final class MeetingRoomInputs {

    private MeetingRoomInputs() {
    }

    record Query(
            @NotNull @Min(1) @Schema(description = "最少容纳人数") Integer minAttendees,
            @NotEmpty @Schema(description = "按首选到备选排列的时间段") List<Slot> slots) {
    }

    record Slot(
            @NotNull @Schema(description = "日期 yyyy-MM-dd") LocalDate date,
            @NotNull @Schema(description = "开始时间 HH:mm") LocalTime startTime,
            @NotNull @Schema(description = "结束时间 HH:mm") LocalTime endTime) {
    }

    record Book(
            @NotNull @Schema(description = "房间 ID") String roomId,
            @NotNull @Schema(description = "日期 yyyy-MM-dd") LocalDate date,
            @NotNull @Schema(description = "开始时间 HH:mm") LocalTime startTime,
            @NotNull @Schema(description = "结束时间 HH:mm") LocalTime endTime,
            @NotNull @Min(1) @Schema(description = "参会人数") Integer attendees) {
    }

    record Cancel(
            @NotNull @Schema(description = "预订编号") String bookingId) {
    }

    record Reschedule(
            @NotNull @Schema(description = "预订编号") String bookingId,
            @NotNull @Schema(description = "新日期 yyyy-MM-dd") LocalDate date,
            @NotNull @Schema(description = "新开始时间 HH:mm") LocalTime startTime,
            @NotNull @Schema(description = "新结束时间 HH:mm") LocalTime endTime) {
    }
}
