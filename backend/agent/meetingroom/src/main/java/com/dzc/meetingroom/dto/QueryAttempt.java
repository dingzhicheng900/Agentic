package com.dzc.meetingroom.dto;

import com.dzc.meetingroom.enums.MeetingRoomStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/** 一个时间段的查询尝试，用于证明首选与备选的执行顺序。 */
@Schema(description = "一个时间段的查询尝试")
public record QueryAttempt(

        @Schema(description = "本次尝试查询的时间段", accessMode = Schema.AccessMode.READ_ONLY)
        TimeSlot slot,

        @Schema(description = "本次尝试的查询结果：FOUND 找到房间，EMPTY 无房",
                allowableValues = {"FOUND", "EMPTY"}, accessMode = Schema.AccessMode.READ_ONLY)
        MeetingRoomStatus status,

        @Schema(description = "满足人数要求的空闲房间，按容量升序，同容量按房间号升序；无房时为空列表",
                accessMode = Schema.AccessMode.READ_ONLY)
        List<RoomView> rooms) {

    public QueryAttempt {
        rooms = List.copyOf(rooms);
    }

    public static QueryAttempt of(TimeSlot slot, List<RoomView> rooms) {
        return new QueryAttempt(slot, rooms.isEmpty() ? MeetingRoomStatus.EMPTY : MeetingRoomStatus.FOUND, rooms);
    }
}
