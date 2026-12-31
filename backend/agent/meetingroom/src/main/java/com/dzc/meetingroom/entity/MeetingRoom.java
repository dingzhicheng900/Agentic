package com.dzc.meetingroom.entity;

import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.Table;
import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 会议室表实体（meeting_rooms）。房间是静态种子数据（见 webagent 的 schema.sql），
 * 查询只取 active 房间；停用保留记录，避免历史预订引用悬空。
 */
@Data
@AllArgsConstructor
@Table("meeting_rooms")
public class MeetingRoom {

    @Id
    @Column(comment = "会议室 id，如 room-302")
    private String id;

    @Column(comment = "会议室编号，如 302，唯一")
    private String roomNumber;

    @Column(comment = "会议室可容纳人数")
    private Integer capacity;

    @Column(comment = "是否启用；false 不可查询和预订")
    private Boolean active;
}
