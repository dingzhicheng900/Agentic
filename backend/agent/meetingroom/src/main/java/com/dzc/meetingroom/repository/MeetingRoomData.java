package com.dzc.meetingroom.repository;

import com.dzc.meetingroom.model.Booking;
import com.dzc.meetingroom.model.MeetingRoom;

import java.util.List;

/** JSON mock 文件的版本化快照。 */
public record MeetingRoomData(int version, List<MeetingRoom> rooms, List<Booking> bookings) {

    public MeetingRoomData {
        rooms = List.copyOf(rooms);
        bookings = List.copyOf(bookings);
    }

    /** 例：首次启动写入 5 个演示房间，之后只读取，不覆盖用户预订。 */
    public static MeetingRoomData initialData() {
        return new MeetingRoomData(1, List.of(
                new MeetingRoom("room-101", "101", 4, true),
                new MeetingRoom("room-201", "201", 6, true),
                new MeetingRoom("room-202", "202", 8, true),
                new MeetingRoom("room-302", "302", 8, true),
                new MeetingRoom("room-501", "501", 12, true)), List.of());
    }

    public MeetingRoomData withBookings(List<Booking> updated) {
        return new MeetingRoomData(version, rooms, updated);
    }
}
