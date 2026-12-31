package com.dzc.meetingroom.validator;

import com.dzc.meetingroom.entity.Booking;
import com.dzc.meetingroom.entity.MeetingRoom;
import com.dzc.meetingroom.enums.MeetingRoomStatus;
import com.dzc.meetingroom.exception.MeetingRoomException;
import com.dzc.meetingroom.template.BookingTemplate;

import java.util.List;

/** 只判断业务规则。调用方在事务内提供锁定的房间、预订和查询到的冲突记录。 */
public final class BookingValidator {

    private BookingValidator() {
    }

    public static MeetingRoom requireRoom(MeetingRoom room) {
        if (room == null) {
            throw new MeetingRoomException(MeetingRoomStatus.NOT_FOUND, "房间不存在");
        }
        return room;
    }

    public static Booking requireOwner(Booking booking, String userId) {
        if (booking == null) {
            throw new MeetingRoomException(MeetingRoomStatus.NOT_FOUND, "预订不存在或无权操作");
        }
        if (!booking.getUserId().equals(userId)) {
            throw new MeetingRoomException(MeetingRoomStatus.FORBIDDEN, "预订不存在或无权操作");
        }
        return booking;
    }

    public static void ensureBookable(MeetingRoom room, int attendees, List<Booking> overlaps) {
        ensureActive(room);
        if (room.getCapacity() < attendees) {
            throw new MeetingRoomException(MeetingRoomStatus.INVALID_ARGUMENT,
                    BookingTemplate.insufficientCapacity(room.getRoomNumber(), room.getCapacity()));
        }
        if (!overlaps.isEmpty()) {
            throw new MeetingRoomException(MeetingRoomStatus.CONFLICT, "房间在该时间段已被预订");
        }
    }

    public static void ensureReschedulable(Booking booking) {
        if (!booking.isActive()) {
            throw new MeetingRoomException(MeetingRoomStatus.CONFLICT, "已取消的预订不能改期");
        }
    }

    public static void ensureActive(MeetingRoom room) {
        if (!Boolean.TRUE.equals(room.getActive())) {
            throw new MeetingRoomException(MeetingRoomStatus.CONFLICT, "房间已停用，不能预订或改期");
        }
    }

    public static void ensureNoOtherBooking(Booking booking, List<Booking> overlaps) {
        if (overlaps.stream().anyMatch(other -> !other.getId().equals(booking.getId()))) {
            throw new MeetingRoomException(MeetingRoomStatus.CONFLICT, "房间在新时间段已被预订");
        }
    }
}
