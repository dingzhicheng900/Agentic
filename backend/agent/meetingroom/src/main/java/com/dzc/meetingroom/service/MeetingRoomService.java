package com.dzc.meetingroom.service;

import com.dzc.meetingroom.dto.BookingView;
import com.dzc.meetingroom.dto.MeetingRoomToolResult;
import com.dzc.meetingroom.dto.QueryAttempt;
import com.dzc.meetingroom.dto.RoomView;
import com.dzc.meetingroom.enums.BookingStatus;
import com.dzc.meetingroom.enums.MeetingRoomStatus;
import com.dzc.meetingroom.exception.MeetingRoomException;
import com.dzc.meetingroom.entity.Booking;
import com.dzc.meetingroom.entity.MeetingRoom;
import com.dzc.meetingroom.dto.TimeSlot;
import com.dzc.meetingroom.repository.MeetingRoomData;
import com.dzc.meetingroom.repository.MeetingRoomRepository;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** 会议室查询与预订的确定性业务服务。 */
public class MeetingRoomService {

    private final MeetingRoomRepository repository;
    private final Clock clock;

    /** 例：new MeetingRoomService(repository, Clock.system(ZoneId.of("Asia/Shanghai")))。 */
    public MeetingRoomService(MeetingRoomRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** 例：query([14:00-15:00, 15:00-16:00], 6) 命中首选后不会查询备选。 */
    public MeetingRoomToolResult query(List<TimeSlot> slots, int minAttendees) {
        validateAttendees(minAttendees);
        if (slots == null || slots.isEmpty()) {
            throw invalid("至少提供一个查询时间段");
        }
        slots.forEach(this::validateSlot);

        MeetingRoomData data = repository.read();
        List<QueryAttempt> attempts = new ArrayList<>();
        for (TimeSlot slot : slots) {
            List<RoomView> rooms = data.rooms().stream()
                    .filter(room -> Boolean.TRUE.equals(room.getActive()))
                    .filter(room -> room.getCapacity() >= minAttendees)
                    .filter(room -> isFree(data, room, slot))
                    .sorted(Comparator.comparingInt(MeetingRoom::getCapacity)
                            .thenComparing(MeetingRoom::getRoomNumber))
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
    public MeetingRoomToolResult book(String userId, String roomId, TimeSlot slot, int attendees, String operationId) {
        validateUser(userId);
        validateText(roomId, "roomId");
        validateSlot(slot);
        validateAttendees(attendees);
        String normalizedOperationId = normalize(operationId);

        return repository.update(data -> {
            Booking existing = findActiveExactBooking(data, userId, roomId, slot, attendees);
            if (existing != null) {
                return MeetingRoomRepository.Update.unchanged(data,
                        MeetingRoomToolResult.booking(MeetingRoomStatus.BOOKED, "该预订已存在", toBookingView(data, existing)));
            }

            MeetingRoom room = findActiveRoom(data, roomId);
            if (room.getCapacity() < attendees) {
                throw invalid("房间 " + room.getRoomNumber() + " 最多可坐 " + room.getCapacity() + " 人，不满足人数要求");
            }
            if (!isFree(data, room, slot)) {
                throw new MeetingRoomException(MeetingRoomStatus.CONFLICT, "房间在该时间段已被预订");
            }

            long now = clock.millis();
            Booking booking = new Booking(UUID.randomUUID().toString(), userId, roomId, slot.date(),
                    slot.startTime(), slot.endTime(), attendees, BookingStatus.ACTIVE,
                    normalizedOperationId, now, now);
            List<Booking> updated = new ArrayList<>(data.bookings());
            updated.add(booking);
            return MeetingRoomRepository.Update.changed(data.withBookings(updated),
                    MeetingRoomToolResult.booking(MeetingRoomStatus.BOOKED, "预订成功", toBookingView(data, booking)));
        });
    }

    /** 例：cancel("u1", "booking-1") 重复调用仍返回已取消。 */
    public MeetingRoomToolResult cancel(String userId, String bookingId) {
        validateUser(userId);
        validateText(bookingId, "bookingId");
        return repository.update(data -> {
            Booking booking = findBooking(data, bookingId);
            ensureOwner(booking, userId);
            if (booking.getStatus() == BookingStatus.CANCELED) {
                return MeetingRoomRepository.Update.unchanged(data,
                        MeetingRoomToolResult.booking(MeetingRoomStatus.CANCELED, "预订已取消", toBookingView(data, booking)));
            }

            Booking canceled = withStatus(booking, BookingStatus.CANCELED, clock.millis());
            List<Booking> updated = replaceBooking(data, canceled);
            return MeetingRoomRepository.Update.changed(data.withBookings(updated),
                    MeetingRoomToolResult.booking(MeetingRoomStatus.CANCELED, "预订已取消", toBookingView(data, canceled)));
        });
    }

    /** 例：reschedule("u1", "booking-1", newSlot) 冲突时原预订保持不变。 */
    public MeetingRoomToolResult reschedule(String userId, String bookingId, TimeSlot newSlot) {
        validateUser(userId);
        validateText(bookingId, "bookingId");
        validateSlot(newSlot);
        return repository.update(data -> {
            Booking booking = findBooking(data, bookingId);
            ensureOwner(booking, userId);
            if (booking.getStatus() == BookingStatus.CANCELED) {
                throw new MeetingRoomException(MeetingRoomStatus.CONFLICT, "已取消的预订不能改期");
            }
            if (booking.getBookingDate().equals(newSlot.date()) && booking.getStartTime().equals(newSlot.startTime())
                    && booking.getEndTime().equals(newSlot.endTime())) {
                return MeetingRoomRepository.Update.unchanged(data,
                        MeetingRoomToolResult.booking(MeetingRoomStatus.RESCHEDULED, "预订时间未变化", toBookingView(data, booking)));
            }

            MeetingRoom room = findActiveRoom(data, booking.getRoomId());
            if (!isFree(data, room, newSlot, booking.getId())) {
                throw new MeetingRoomException(MeetingRoomStatus.CONFLICT, "房间在新时间段已被预订");
            }
            Booking rescheduled = new Booking(booking.getId(), booking.getUserId(), booking.getRoomId(), newSlot.date(),
                    newSlot.startTime(), newSlot.endTime(), booking.getAttendees(), booking.getStatus(),
                    booking.getOperationId(), booking.getCreatedAt(), clock.millis());
            List<Booking> updated = replaceBooking(data, rescheduled);
            return MeetingRoomRepository.Update.changed(data.withBookings(updated),
                    MeetingRoomToolResult.booking(MeetingRoomStatus.RESCHEDULED, "改期成功", toBookingView(data, rescheduled)));
        });
    }

    /** 例：isFree(data, room, slot) 对相邻时段返回 true，对部分重叠返回 false。 */
    private boolean isFree(MeetingRoomData data, MeetingRoom room, TimeSlot slot) {
        return isFree(data, room, slot, null);
    }

    private boolean isFree(MeetingRoomData data, MeetingRoom room, TimeSlot slot, String excludeBookingId) {
        return data.bookings().stream()
                .filter(booking -> booking.getStatus() == BookingStatus.ACTIVE)
                .filter(booking -> booking.getRoomId().equals(room.getId()))
                .filter(booking -> booking.getBookingDate().equals(slot.date()))
                .filter(booking -> !booking.getId().equals(excludeBookingId))
                .noneMatch(booking -> slot.startTime().isBefore(booking.getEndTime())
                        && slot.endTime().isAfter(booking.getStartTime()));
    }

    private Booking findActiveExactBooking(MeetingRoomData data, String userId, String roomId,
                                            TimeSlot slot, int attendees) {
        return data.bookings().stream()
                .filter(booking -> booking.getStatus() == BookingStatus.ACTIVE)
                .filter(booking -> booking.getUserId().equals(userId))
                .filter(booking -> booking.getRoomId().equals(roomId))
                .filter(booking -> booking.getBookingDate().equals(slot.date()))
                .filter(booking -> booking.getStartTime().equals(slot.startTime()))
                .filter(booking -> booking.getEndTime().equals(slot.endTime()))
                .filter(booking -> booking.getAttendees() == attendees)
                .findFirst()
                .orElse(null);
    }

    private MeetingRoom findActiveRoom(MeetingRoomData data, String roomId) {
        MeetingRoom room = findRoom(data, roomId);
        if (!Boolean.TRUE.equals(room.getActive())) {
            throw new MeetingRoomException(MeetingRoomStatus.CONFLICT, "房间已停用，不能预订或改期");
        }
        return room;
    }

    private MeetingRoom findRoom(MeetingRoomData data, String roomId) {
        return data.rooms().stream()
                .filter(room -> room.getId().equals(roomId))
                .findFirst()
                .orElseThrow(() -> new MeetingRoomException(MeetingRoomStatus.NOT_FOUND, "房间不存在"));
    }

    private Booking findBooking(MeetingRoomData data, String bookingId) {
        return data.bookings().stream()
                .filter(booking -> booking.getId().equals(bookingId))
                .findFirst()
                .orElseThrow(() -> new MeetingRoomException(MeetingRoomStatus.NOT_FOUND, "预订不存在或无权操作"));
    }

    private void ensureOwner(Booking booking, String userId) {
        if (!booking.getUserId().equals(userId)) {
            throw new MeetingRoomException(MeetingRoomStatus.FORBIDDEN, "预订不存在或无权操作");
        }
    }

    private Booking withStatus(Booking booking, BookingStatus status, long updatedAt) {
        return new Booking(booking.getId(), booking.getUserId(), booking.getRoomId(), booking.getBookingDate(), booking.getStartTime(),
                booking.getEndTime(), booking.getAttendees(), status, booking.getOperationId(), booking.getCreatedAt(), updatedAt);
    }

    private List<Booking> replaceBooking(MeetingRoomData data, Booking updated) {
        List<Booking> bookings = new ArrayList<>(data.bookings());
        for (int i = 0; i < bookings.size(); i++) {
            if (bookings.get(i).getId().equals(updated.getId())) {
                bookings.set(i, updated);
                return bookings;
            }
        }
        throw new MeetingRoomException(MeetingRoomStatus.NOT_FOUND, "预订不存在或无权操作");
    }

    private BookingView toBookingView(MeetingRoomData data, Booking booking) {
        MeetingRoom room = findRoom(data, booking.getRoomId());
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
