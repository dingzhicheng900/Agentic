package com.dzc.meetingroom.exception;

import com.dzc.meetingroom.enums.MeetingRoomStatus;

/** 可预期的业务错误；工具会把它转成结构化结果而不是堆栈。 */
public class MeetingRoomException extends RuntimeException {

    private final MeetingRoomStatus status;

    public MeetingRoomException(MeetingRoomStatus status, String message) {
        super(message);
        this.status = status;
    }

    public MeetingRoomStatus getStatus() {
        return status;
    }
}
