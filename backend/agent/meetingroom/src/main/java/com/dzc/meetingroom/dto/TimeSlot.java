package com.dzc.meetingroom.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;

import java.time.LocalDate;
import java.time.LocalTime;

/** 半开区间 [startTime, endTime) 对应的本地日期与时间。 */
@Schema(description = "本地日期与时间段，结束时间不包含在区间内")
public record TimeSlot(

        @Schema(description = "时间段所属日期，ISO 本地日期格式", example = "2026-12-17")
        LocalDate date,

        @Schema(description = "开始时间，ISO 本地时间格式", example = "14:00:00")
        LocalTime startTime,

        @Schema(description = "结束时间，ISO 本地时间格式；必须晚于开始时间", example = "15:00:00")
        LocalTime endTime) {

    /** 例：TimeSlot.of(2026-12-17, 14:00, 15:00)。 */
    public static TimeSlot of(LocalDate date, LocalTime startTime, LocalTime endTime) {
        return new TimeSlot(date, startTime, endTime);
    }

    @AssertTrue(message = "时间段必须包含日期、开始时间和结束时间，且结束时间必须晚于开始时间")
    public boolean isValid() {
        return date != null && startTime != null && endTime != null && endTime.isAfter(startTime);
    }
}
