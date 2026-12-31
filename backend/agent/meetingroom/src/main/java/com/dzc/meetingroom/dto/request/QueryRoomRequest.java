package com.dzc.meetingroom.dto.request;

import com.dzc.meetingroom.dto.TimeSlot;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.List;

public record QueryRoomRequest(
        @NotEmpty(message = "至少提供一个查询时间段")
        List<@NotNull(message = "查询时间段不能为空") @Valid TimeSlot> slots,
        @NotNull(message = "minAttendees 必填") @Positive(message = "人数必须是大于 0 的整数") Integer minAttendees) {

    public QueryRoomRequest {
        slots = slots == null ? null : slots.stream().toList();
    }
}
