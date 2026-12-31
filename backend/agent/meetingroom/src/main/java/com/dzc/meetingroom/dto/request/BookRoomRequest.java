package com.dzc.meetingroom.dto.request;

import com.dzc.meetingroom.dto.TimeSlot;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record BookRoomRequest(
        @NotBlank(message = "用户不能为空") String userId,
        @NotBlank(message = "roomId 不能为空") String roomId,
        @Valid @NotNull(message = "预订时间段不能为空") TimeSlot slot,
        @NotNull(message = "attendees 必填") @Positive(message = "人数必须是大于 0 的整数") Integer attendees,
        String operationId) {

    public BookRoomRequest {
        operationId = operationId == null || operationId.isBlank() ? null : operationId.trim();
    }
}
