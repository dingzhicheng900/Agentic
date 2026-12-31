package com.dzc.meetingroom.service;

import com.dzc.meetingroom.dto.BookingView;
import com.dzc.meetingroom.dto.MeetingRoomToolResult;
import com.dzc.meetingroom.dto.QueryAttempt;
import com.dzc.meetingroom.dto.RoomView;
import com.dzc.meetingroom.dto.TimeSlot;
import com.dzc.meetingroom.entity.Booking;
import com.dzc.meetingroom.entity.MeetingRoom;
import com.dzc.meetingroom.enums.BookingStatus;
import com.dzc.meetingroom.enums.MeetingRoomStatus;
import com.dzc.meetingroom.exception.MeetingRoomException;
import com.dzc.meetingroom.mapper.BookingMapper;
import com.dzc.meetingroom.mapper.MeetingRoomMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 会议室查询与预订服务。 */
@RequiredArgsConstructor
public class MeetingRoomService {

    private final MeetingRoomMapper roomMapper;
    private final BookingMapper bookingMapper;
    private final Clock clock;

    /** 例：query([14:00-15:00, 15:00-16:00], 6) 命中首选后不会查询备选。 */
    public MeetingRoomToolResult query(List<TimeSlot> slots, int minAttendees) {
        validateAttendees(minAttendees);
        if (slots == null || slots.isEmpty()) {
            throw invalid("至少提供一个查询时间段");
        }
        slots.forEach(this::validateSlot);

        List<QueryAttempt> attempts = new ArrayList<>();
        for (TimeSlot slot : slots) {
            List<RoomView> rooms = roomMapper.findAvailable(slot, minAttendees).stream()
                    .map(RoomView::from)
                    .toList();
            attempts.add(new QueryAttempt(slot, rooms.isEmpty() ? MeetingRoomStatus.EMPTY : MeetingRoomStatus.FOUND, rooms));
            if (!rooms.isEmpty()) {
                return MeetingRoomToolResult.found(List.copyOf(attempts));
            }
        }
        return MeetingRoomToolResult.empty(List.copyOf(attempts));
    }

    /** 例：book("u1", "room-302", slot, 6, "call-1") 返回带预订编号的结果。 */
    @Transactional
    public MeetingRoomToolResult book(String userId, String roomId, TimeSlot slot, int attendees, String operationId) {
        validateUser(userId);
        validateText(roomId, "roomId");
        validateSlot(slot);
        validateAttendees(attendees);

        MeetingRoom room = roomMapper.lockById(roomId);
        if (room == null) {
            throw new MeetingRoomException(MeetingRoomStatus.NOT_FOUND, "房间不存在");
        }
        List<Booking> overlaps = bookingMapper.findOverlapping(roomId, slot);
        for (Booking existing : overlaps) {
            if (existing.getUserId().equals(userId) && existing.getAttendees() == attendees && sameSlot(existing, slot)) {
                return MeetingRoomToolResult.booking(MeetingRoomStatus.BOOKED, "该预订已存在", toBookingView(room, existing));
            }
        }

        ensureActive(room);
        if (room.getCapacity() < attendees) {
            throw invalid("房间 " + room.getRoomNumber() + " 最多可坐 " + room.getCapacity() + " 人，不满足人数要求");
        }
        if (!overlaps.isEmpty()) {
            throw new MeetingRoomException(MeetingRoomStatus.CONFLICT, "房间在该时间段已被预订");
        }

        long now = clock.millis();
        Booking booking = new Booking(UUID.randomUUID().toString(), userId, roomId, slot.date(),
                slot.startTime(), slot.endTime(), attendees, BookingStatus.ACTIVE, normalize(operationId), now, now);
        bookingMapper.insert(booking);
        return MeetingRoomToolResult.booking(MeetingRoomStatus.BOOKED, "预订成功", toBookingView(room, booking));
    }

    /** 重复取消直接返回已取消的预订。 */
    @Transactional
    public MeetingRoomToolResult cancel(String userId, String bookingId) {
        validateUser(userId);
        validateText(bookingId, "bookingId");
        Booking booking = lockOwnedBooking(userId, bookingId);
        if (booking.getStatus() != BookingStatus.CANCELED) {
            booking.setStatus(BookingStatus.CANCELED);
            booking.setUpdatedAt(clock.millis());
            bookingMapper.update(booking);
        }
        MeetingRoom room = roomMapper.selectOneById(booking.getRoomId());
        return MeetingRoomToolResult.booking(MeetingRoomStatus.CANCELED, "预订已取消", toBookingView(room, booking));
    }

    /** 改期时允许新时段与原预订重叠。 */
    @Transactional
    public MeetingRoomToolResult reschedule(String userId, String bookingId, TimeSlot newSlot) {
        validateUser(userId);
        validateText(bookingId, "bookingId");
        validateSlot(newSlot);
        Booking booking = lockOwnedBooking(userId, bookingId);
        if (booking.getStatus() == BookingStatus.CANCELED) {
            throw new MeetingRoomException(MeetingRoomStatus.CONFLICT, "已取消的预订不能改期");
        }

        MeetingRoom room = roomMapper.lockById(booking.getRoomId());
        if (sameSlot(booking, newSlot)) {
            return MeetingRoomToolResult.booking(MeetingRoomStatus.RESCHEDULED, "预订时间未变化", toBookingView(room, booking));
        }
        ensureActive(room);
        boolean conflict = bookingMapper.findOverlapping(room.getId(), newSlot).stream()
                .anyMatch(other -> !other.getId().equals(bookingId));
        if (conflict) {
            throw new MeetingRoomException(MeetingRoomStatus.CONFLICT, "房间在新时间段已被预订");
        }

        booking.setBookingDate(newSlot.date());
        booking.setStartTime(newSlot.startTime());
        booking.setEndTime(newSlot.endTime());
        booking.setUpdatedAt(clock.millis());
        bookingMapper.update(booking);
        return MeetingRoomToolResult.booking(MeetingRoomStatus.RESCHEDULED, "改期成功", toBookingView(room, booking));
    }

    private boolean sameSlot(Booking booking, TimeSlot slot) {
        return booking.getBookingDate().equals(slot.date())
                && booking.getStartTime().equals(slot.startTime())
                && booking.getEndTime().equals(slot.endTime());
    }

    private void ensureActive(MeetingRoom room) {
        if (!Boolean.TRUE.equals(room.getActive())) {
            throw new MeetingRoomException(MeetingRoomStatus.CONFLICT, "房间已停用，不能预订或改期");
        }
    }

    private Booking lockOwnedBooking(String userId, String bookingId) {
        Booking booking = bookingMapper.lockById(bookingId);
        if (booking == null) {
            throw new MeetingRoomException(MeetingRoomStatus.NOT_FOUND, "预订不存在或无权操作");
        }
        if (!booking.getUserId().equals(userId)) {
            throw new MeetingRoomException(MeetingRoomStatus.FORBIDDEN, "预订不存在或无权操作");
        }
        return booking;
    }

    private BookingView toBookingView(MeetingRoom room, Booking booking) {
        return new BookingView(booking.getId(), room.getId(), room.getRoomNumber(), room.getCapacity(), booking.getBookingDate(),
                booking.getStartTime(), booking.getEndTime(), booking.getAttendees(), booking.getStatus());
    }

    private void validateSlot(TimeSlot slot) {
        if (slot == null || !slot.isValid()) {
            throw invalid("时间段必须包含日期、开始时间和结束时间，且结束时间必须晚于开始时间");
        }
    }

    private void validateAttendees(int attendees) {
        if (attendees <= 0) {
            throw invalid("人数必须是大于 0 的整数");
        }
    }

    private void validateUser(String userId) {
        validateText(userId, "userId");
    }

    private void validateText(String value, String name) {
        if (normalize(value) == null) {
            throw invalid(name + " 不能为空");
        }
    }

    private MeetingRoomException invalid(String message) {
        return new MeetingRoomException(MeetingRoomStatus.INVALID_ARGUMENT, message);
    }

    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
