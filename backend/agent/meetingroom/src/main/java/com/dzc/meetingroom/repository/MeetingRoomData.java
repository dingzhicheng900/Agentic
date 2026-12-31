package com.dzc.meetingroom.repository;

import com.dzc.meetingroom.entity.Booking;
import com.dzc.meetingroom.entity.MeetingRoom;

import java.util.List;

/** 会议室数据的不可变快照：房间 + 全部预订。 */
public record MeetingRoomData(List<MeetingRoom> rooms, List<Booking> bookings) {

    public MeetingRoomData {
        rooms = List.copyOf(rooms);
        bookings = List.copyOf(bookings);
    }

    /** 例：测试用的 5 个演示房间（数据库种子数据在 webagent 的 schema.sql）。 */
    public static MeetingRoomData initialData() {
        return new MeetingRoomData(List.of(
                new MeetingRoom("room-101", "101", 4, true),
                new MeetingRoom("room-201", "201", 6, true),
                new MeetingRoom("room-202", "202", 8, true),
                new MeetingRoom("room-302", "302", 8, true),
                new MeetingRoom("room-501", "501", 12, true)), List.of());
    }

    public MeetingRoomData withBookings(List<Booking> updated) {
        return new MeetingRoomData(rooms, updated);
    }
}
