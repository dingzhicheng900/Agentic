package com.dzc.meetingroom.dto.request;

import com.dzc.meetingroom.dto.TimeSlot;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record RescheduleBookingRequest(
        @NotBlank(message = "用户不能为空") String userId,
        @NotBlank(message = "bookingId 不能为空") String bookingId,
        @Valid @NotNull(message = "改期时间段不能为空") TimeSlot newSlot) {
}
