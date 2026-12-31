package com.dzc.meetingroom;

import com.dzc.meetingroom.dto.BookingResult;
import com.dzc.meetingroom.dto.BookingResult.Outcome;
import com.dzc.meetingroom.dto.QueryAttempt;
import com.dzc.meetingroom.dto.RoomView;
import com.dzc.meetingroom.dto.TimeSlot;
import com.dzc.meetingroom.dto.request.BookRoomRequest;
import com.dzc.meetingroom.dto.request.CancelBookingRequest;
import com.dzc.meetingroom.dto.request.QueryRoomRequest;
import com.dzc.meetingroom.dto.request.RescheduleBookingRequest;
import com.dzc.meetingroom.entity.Booking;
import com.dzc.meetingroom.entity.MeetingRoom;
import com.dzc.meetingroom.enums.BookingStatus;
import com.dzc.meetingroom.enums.MeetingRoomStatus;
import com.dzc.meetingroom.exception.MeetingRoomException;
import com.dzc.meetingroom.service.MeetingRoomService;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** 会议室确定性业务规则：顺序、短路、容量、冲突、权限与幂等。 */
class MeetingRoomServiceTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 17);
    private static final LocalTime TWO = LocalTime.of(14, 0);
    private static final LocalTime THREE = LocalTime.of(15, 0);
    private static final LocalTime FOUR = LocalTime.of(16, 0);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-16T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void preferredHitSkipsFallbackAndSortsByCapacity() {
        MeetingRoomService service = new MeetingRoomFixture(List.of(
                new MeetingRoom("room-302", "302", 8, true),
                new MeetingRoom("room-201", "201", 6, true)), List.of()).service(CLOCK);

        List<QueryAttempt> result = service.query(new QueryRoomRequest(List.of(slot(TWO, THREE), slot(THREE, FOUR)), 6));

        assertThat(result.getLast().status()).isEqualTo(MeetingRoomStatus.FOUND);
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().rooms()).extracting(RoomView::roomNumber)
                .containsExactly("201", "302");
    }

    @Test
    void emptyPreferredQueriesExplicitFallback() {
        MeetingRoomService service = dataWithBooking(TWO, THREE).service(CLOCK);

        List<QueryAttempt> result = service.query(new QueryRoomRequest(List.of(slot(TWO, THREE), slot(THREE, FOUR)), 6));

        assertThat(result.getLast().status()).isEqualTo(MeetingRoomStatus.FOUND);
        assertThat(result).hasSize(2);
        assertThat(result.getFirst().status()).isEqualTo(MeetingRoomStatus.EMPTY);
        assertThat(result.getLast().rooms()).extracting(RoomView::roomNumber).containsExactly("302");
    }

    @Test
    void noExplicitFallbackDoesNotInventAnotherSlot() {
        MeetingRoomService service = dataWithBooking(TWO, THREE).service(CLOCK);

        List<QueryAttempt> result = service.query(new QueryRoomRequest(List.of(slot(TWO, THREE)), 6));

        assertThat(result.getLast().status()).isEqualTo(MeetingRoomStatus.EMPTY);
        assertThat(result).hasSize(1);
    }

    @Test
    void capacityFilterExcludesSmallRoomsAndSortsByRoomNumber() {
        MeetingRoomService service = new MeetingRoomFixture(List.of(
                new MeetingRoom("room-101", "101", 4, true),
                new MeetingRoom("room-302", "302", 8, true),
                new MeetingRoom("room-202", "202", 8, true),
                new MeetingRoom("room-201", "201", 6, true)), List.of()).service(CLOCK);

        List<QueryAttempt> result = service.query(new QueryRoomRequest(List.of(slot(TWO, THREE)), 8));

        assertThat(result.getFirst().rooms()).extracting(RoomView::roomNumber)
                .containsExactly("202", "302");
    }

    @Test
    void adjacentTimeSlotsDoNotConflict() {
        MeetingRoomService service = dataWithBooking(TWO, THREE).service(CLOCK);

        List<QueryAttempt> result = service.query(new QueryRoomRequest(List.of(slot(THREE, FOUR)), 6));

        assertThat(result.getLast().status()).isEqualTo(MeetingRoomStatus.FOUND);
    }

    @Test
    void bookingIsIdempotentForSameActiveBooking() {
        MeetingRoomFixture fixture = new MeetingRoomFixture();
        MeetingRoomService service = fixture.service(CLOCK);

        BookingResult first = service.book(new BookRoomRequest("u1", "room-302", slot(TWO, THREE), 6, "call-1"));
        BookingResult second = service.book(new BookRoomRequest("u1", "room-302", slot(TWO, THREE), 6, "call-2"));

        assertThat(first.outcome()).isEqualTo(Outcome.CREATED);
        assertThat(second.booking().bookingId()).isEqualTo(first.booking().bookingId());
        assertThat(fixture.bookings).hasSize(1);
    }

    @Test
    void canceledBookingCanBeBookedAgainAsNewActiveBooking() {
        MeetingRoomFixture fixture = new MeetingRoomFixture();
        MeetingRoomService service = fixture.service(CLOCK);
        BookRoomRequest request = new BookRoomRequest("u1", "room-302", slot(TWO, THREE), 6, "call-1");
        String bookingId = service.book(request).booking().bookingId();
        service.cancel(new CancelBookingRequest("u1", bookingId));

        BookingResult retry = service.book(new BookRoomRequest("u1", "room-302", slot(TWO, THREE), 6, "call-2"));

        assertThat(retry.outcome()).isEqualTo(Outcome.CREATED);
        assertThat(retry.booking().bookingId()).isNotEqualTo(bookingId);
        assertThat(retry.booking().status()).isEqualTo(BookingStatus.ACTIVE);
    }

    @Test
    void inactiveRoomCannotBeBooked() {
        MeetingRoomFixture fixture = new MeetingRoomFixture(
                List.of(new MeetingRoom("room-302", "302", 8, false)), List.of());
        MeetingRoomService service = fixture.service(CLOCK);

        assertThatThrownBy(() -> service.book(new BookRoomRequest("u1", "room-302", slot(TWO, THREE), 6, "call-1")))
                .isInstanceOfSatisfying(MeetingRoomException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(MeetingRoomStatus.CONFLICT));
    }

    @Test
    void inactiveRoomCannotBeRescheduled() {
        Booking booking = new Booking("booking-1", "u1", "room-302", DATE, TWO, THREE, 6,
                BookingStatus.ACTIVE, "seed", 0L, 0L);
        MeetingRoomService service = new MeetingRoomFixture(
                List.of(new MeetingRoom("room-302", "302", 8, false)), List.of(booking)).service(CLOCK);

        assertThatThrownBy(() -> service.reschedule(new RescheduleBookingRequest("u1", "booking-1", slot(THREE, FOUR))))
                .isInstanceOfSatisfying(MeetingRoomException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(MeetingRoomStatus.CONFLICT));
    }

    @Test
    void bookingConflictDoesNotWrite() {
        MeetingRoomFixture fixture = dataWithBooking(TWO, THREE);
        MeetingRoomService service = fixture.service(CLOCK);

        assertThatThrownBy(() -> service.book(new BookRoomRequest("u2", "room-302", slot(TWO, THREE), 6, "call-2")))
                .isInstanceOfSatisfying(MeetingRoomException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(MeetingRoomStatus.CONFLICT));
        assertThat(fixture.bookings).hasSize(1);
    }

    @Test
    void bookingRejectsInsufficientCapacity() {
        MeetingRoomService service = new MeetingRoomFixture().service(CLOCK);

        assertThatThrownBy(() -> service.book(new BookRoomRequest("u1", "room-201", slot(TWO, THREE), 8, "call-1")))
                .isInstanceOfSatisfying(MeetingRoomException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(MeetingRoomStatus.INVALID_ARGUMENT));
    }

    @Test
    void cancelIsIdempotentAndChecksOwnership() {
        MeetingRoomFixture fixture = new MeetingRoomFixture();
        MeetingRoomService service = fixture.service(CLOCK);
        BookRoomRequest request = new BookRoomRequest("u1", "room-302", slot(TWO, THREE), 6, "call-1");
        String bookingId = service.book(request).booking().bookingId();

        assertThatThrownBy(() -> service.cancel(new CancelBookingRequest("u2", bookingId)))
                .isInstanceOfSatisfying(MeetingRoomException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(MeetingRoomStatus.FORBIDDEN));
        assertThat(service.cancel(new CancelBookingRequest("u1", bookingId)).outcome()).isEqualTo(Outcome.CANCELED);
        assertThat(service.cancel(new CancelBookingRequest("u1", bookingId)).outcome()).isEqualTo(Outcome.CANCELED);
        assertThat(fixture.bookings).hasSize(1);
    }

    @Test
    void rescheduleConflictKeepsOriginalBooking() {
        MeetingRoomFixture fixture = new MeetingRoomFixture();
        MeetingRoomService service = fixture.service(CLOCK);
        BookRoomRequest request = new BookRoomRequest("u1", "room-302", slot(TWO, THREE), 6, "call-1");
        String first = service.book(request).booking().bookingId();
        service.book(new BookRoomRequest("u2", "room-302", slot(THREE, FOUR), 6, "call-2"));

        assertThatThrownBy(() -> service.reschedule(new RescheduleBookingRequest("u1", first, slot(THREE, FOUR))))
                .isInstanceOfSatisfying(MeetingRoomException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(MeetingRoomStatus.CONFLICT));
        Booking original = fixture.bookings.stream()
                .filter(booking -> booking.getId().equals(first)).findFirst().orElseThrow();
        assertThat(original.getStartTime()).isEqualTo(TWO);
        assertThat(original.getEndTime()).isEqualTo(THREE);
    }

    @Test
    void rescheduleSuccessUpdatesOnlyTime() {
        MeetingRoomFixture fixture = new MeetingRoomFixture();
        MeetingRoomService service = fixture.service(CLOCK);
        BookRoomRequest request = new BookRoomRequest("u1", "room-302", slot(TWO, THREE), 6, "call-1");
        String bookingId = service.book(request).booking().bookingId();

        BookingResult result = service.reschedule(new RescheduleBookingRequest("u1", bookingId, slot(THREE, FOUR)));

        assertThat(result.outcome()).isEqualTo(Outcome.RESCHEDULED);
        assertThat(result.booking().roomId()).isEqualTo("room-302");
        assertThat(result.booking().startTime()).isEqualTo(THREE);
        assertThat(result.booking().endTime()).isEqualTo(FOUR);
    }

    @Test
    void existingBookingSurvivesRoomDeactivationAndNoOpRetriesDoNotWrite() {
        MeetingRoom room = new MeetingRoom("room-302", "302", 8, true);
        MeetingRoomFixture fixture = new MeetingRoomFixture(List.of(room), List.of());
        MeetingRoomService service = fixture.service(CLOCK);
        BookRoomRequest request = new BookRoomRequest("u1", room.getId(), slot(TWO, THREE), 6, null);
        BookingResult first = service.book(request);
        room.setActive(false);

        BookingResult retry = service.book(request);
        assertThat(retry.outcome()).isEqualTo(Outcome.ALREADY_BOOKED);
        assertThat(retry.booking()).isEqualTo(first.booking());
        RescheduleBookingRequest same = new RescheduleBookingRequest("u1", first.booking().bookingId(), request.slot());
        assertThat(service.reschedule(same).outcome()).isEqualTo(Outcome.TIME_UNCHANGED);
        assertThat(fixture.bookings).hasSize(1);
        verify(fixture.bookingMapper, never()).update(any(Booking.class));
    }

    @Test
    void invalidTimeRangeIsRejectedBeforeQuery() {
        MeetingRoomFixture fixture = new MeetingRoomFixture();
        MeetingRoomService service = fixture.service(CLOCK);
        QueryRoomRequest request = new QueryRoomRequest(List.of(slot(TWO, THREE), slot(THREE, TWO)), 6);

        assertThatThrownBy(() -> service.query(request)).isInstanceOf(ConstraintViolationException.class);
        verifyNoInteractions(fixture.roomMapper, fixture.bookingMapper);
    }

    @Test
    void invalidRequestsNeverReachMappers() {
        MeetingRoomFixture fixture = new MeetingRoomFixture();
        MeetingRoomService service = fixture.service(CLOCK);

        assertThatThrownBy(() -> service.query(new QueryRoomRequest(List.of(), 6)))
                .isInstanceOf(ConstraintViolationException.class);
        assertThatThrownBy(() -> service.book(new BookRoomRequest("u1", "room-302", slot(TWO, THREE), 0, null)))
                .isInstanceOf(ConstraintViolationException.class);
        assertThatThrownBy(() -> service.cancel(new CancelBookingRequest("u1", " ")))
                .isInstanceOf(ConstraintViolationException.class);
        assertThatThrownBy(() -> service.reschedule(new RescheduleBookingRequest("u1", "b1", null)))
                .isInstanceOf(ConstraintViolationException.class);
        verifyNoInteractions(fixture.roomMapper, fixture.bookingMapper);
    }

    private TimeSlot slot(LocalTime start, LocalTime end) {
        return TimeSlot.of(DATE, start, end);
    }

    private MeetingRoomFixture dataWithBooking(LocalTime start, LocalTime end) {
        Booking booking = new Booking("booking-1", "u1", "room-302", DATE, start, end, 6,
                BookingStatus.ACTIVE, "seed", 0L, 0L);
        return new MeetingRoomFixture(List.of(new MeetingRoom("room-302", "302", 8, true)), List.of(booking));
    }
}
