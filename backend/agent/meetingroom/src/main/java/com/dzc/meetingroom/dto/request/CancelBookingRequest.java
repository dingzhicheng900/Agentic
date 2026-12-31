package com.dzc.meetingroom.dto.request;

import jakarta.validation.constraints.NotBlank;

public record CancelBookingRequest(
        @NotBlank(message = "用户不能为空") String userId,
        @NotBlank(message = "bookingId 不能为空") String bookingId) {
}
