package com.dzc.meetingroom.dto;

import com.dzc.meetingroom.entity.MeetingRoom;
import io.swagger.v3.oas.annotations.media.Schema;

/** 返回给模型的房间视图，只暴露查询所需字段。 */
@Schema(description = "返回给模型的房间摘要")
public record RoomView(

        @Schema(description = "房间 id", accessMode = Schema.AccessMode.READ_ONLY)
        String roomId,

        @Schema(description = "房间编号", example = "302", accessMode = Schema.AccessMode.READ_ONLY)
        String roomNumber,

        @Schema(description = "房间可容纳人数", example = "8", accessMode = Schema.AccessMode.READ_ONLY)
        int capacity) {

    /** 例：RoomView.from(new MeetingRoom("room-302", "302", 8, true))。 */
    public static RoomView from(MeetingRoom room) {
        return new RoomView(room.getId(), room.getRoomNumber(), room.getCapacity());
    }
}
