package com.dzc.meetingroom.service;

import com.dzc.meetingroom.dto.BookingResult;
import com.dzc.meetingroom.dto.BookingResult.Outcome;
import com.dzc.meetingroom.dto.BookingView;
import com.dzc.meetingroom.dto.QueryAttempt;
import com.dzc.meetingroom.dto.RoomView;
import com.dzc.meetingroom.dto.TimeSlot;
import com.dzc.meetingroom.dto.request.BookRoomRequest;
import com.dzc.meetingroom.dto.request.CancelBookingRequest;
import com.dzc.meetingroom.dto.request.QueryRoomRequest;
import com.dzc.meetingroom.dto.request.RescheduleBookingRequest;
import com.dzc.meetingroom.entity.Booking;
import com.dzc.meetingroom.entity.MeetingRoom;
import com.dzc.meetingroom.mapper.BookingMapper;
import com.dzc.meetingroom.mapper.MeetingRoomMapper;
import com.dzc.meetingroom.validator.BookingValidator;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

/** 按请求顺序查询空房，在事务内协调预订、取消与改期。 */
@Validated
@RequiredArgsConstructor
public class MeetingRoomService {

    private final MeetingRoomMapper roomMapper;
    private final BookingMapper bookingMapper;
    private final Clock clock;

    public List<QueryAttempt> query(@NotNull @Valid QueryRoomRequest request) {
        List<QueryAttempt> attempts = new ArrayList<>();
        for (TimeSlot slot : request.slots()) {
            List<RoomView> rooms = roomMapper.findAvailable(slot, request.minAttendees()).stream()
                    .map(RoomView::from)
                    .toList();
            attempts.add(QueryAttempt.of(slot, rooms));
            if (!rooms.isEmpty()) {
                break;
            }
        }
        return List.copyOf(attempts);
    }

    @Transactional
    public BookingResult book(@NotNull @Valid BookRoomRequest request) {
        MeetingRoom room = BookingValidator.requireRoom(roomMapper.lockById(request.roomId()));
        List<Booking> overlaps = bookingMapper.findOverlapping(room.getId(), request.slot());

        // 重试已有预订时，即使房间后来停用，也返回原预订。
        for (Booking existing : overlaps) {
            if (existing.matches(request)) {
                return new BookingResult(Outcome.ALREADY_BOOKED, BookingView.from(room, existing));
            }
        }
        BookingValidator.ensureBookable(room, request.attendees(), overlaps);

        Booking booking = Booking.create(request, clock.millis());
        bookingMapper.insert(booking);
        return new BookingResult(Outcome.CREATED, BookingView.from(room, booking));
    }

    @Transactional
    public BookingResult cancel(@NotNull @Valid CancelBookingRequest request) {
        Booking booking = lockOwnedBooking(request.bookingId(), request.userId());
        if (booking.isActive()) {
            booking.cancel(clock.millis());
            bookingMapper.update(booking);
        }
        MeetingRoom room = BookingValidator.requireRoom(roomMapper.selectOneById(booking.getRoomId()));
        return new BookingResult(Outcome.CANCELED, BookingView.from(room, booking));
    }

    @Transactional
    public BookingResult reschedule(@NotNull @Valid RescheduleBookingRequest request) {
        Booking booking = lockOwnedBooking(request.bookingId(), request.userId());
        BookingValidator.ensureReschedulable(booking);
        MeetingRoom room = BookingValidator.requireRoom(roomMapper.lockById(booking.getRoomId()));
        if (booking.sameSlot(request.newSlot())) {
            return new BookingResult(Outcome.TIME_UNCHANGED, BookingView.from(room, booking));
        }

        BookingValidator.ensureActive(room);
        List<Booking> overlaps = bookingMapper.findOverlapping(room.getId(), request.newSlot());
        BookingValidator.ensureNoOtherBooking(booking, overlaps);

        booking.reschedule(request.newSlot(), clock.millis());
        bookingMapper.update(booking);
        return new BookingResult(Outcome.RESCHEDULED, BookingView.from(room, booking));
    }

    private Booking lockOwnedBooking(String bookingId, String userId) {
        return BookingValidator.requireOwner(bookingMapper.lockById(bookingId), userId);
    }
}
