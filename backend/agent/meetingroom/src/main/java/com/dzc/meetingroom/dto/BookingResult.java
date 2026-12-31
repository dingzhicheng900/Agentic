package com.dzc.meetingroom.dto;

/** 业务操作的实际结果。工具层负责将结果转换成对外状态和文案。 */
public record BookingResult(Outcome outcome, BookingView booking) {

    public enum Outcome {
        CREATED, ALREADY_BOOKED, CANCELED, RESCHEDULED, TIME_UNCHANGED
    }
}
