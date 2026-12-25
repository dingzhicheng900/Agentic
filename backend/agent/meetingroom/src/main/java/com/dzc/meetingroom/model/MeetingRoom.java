package com.dzc.meetingroom.model;

import io.swagger.v3.oas.annotations.media.Schema;

/** 会议室静态信息。 */
@Schema(description = "会议室静态信息")
public record MeetingRoom(

        @Schema(description = "会议室 id", example = "room-302")
        String id,

        @Schema(description = "会议室编号", example = "302")
        String roomNumber,

        @Schema(description = "会议室可容纳人数", minimum = "1", example = "8")
        int capacity,

        @Schema(description = "是否启用；false 表示不可查询和预订", example = "true")
        boolean active) {
}
