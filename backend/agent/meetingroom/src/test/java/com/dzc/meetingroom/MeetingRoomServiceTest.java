package com.dzc.meetingroom;

import com.dzc.meetingroom.dto.MeetingRoomToolResult;
import com.dzc.meetingroom.dto.RoomView;
import com.dzc.meetingroom.enums.BookingStatus;
import com.dzc.meetingroom.enums.MeetingRoomStatus;
import com.dzc.meetingroom.exception.MeetingRoomException;
import com.dzc.meetingroom.model.Booking;
import com.dzc.meetingroom.model.MeetingRoom;
import com.dzc.meetingroom.model.TimeSlot;
import com.dzc.meetingroom.repository.MeetingRoomData;
import com.dzc.meetingroom.service.MeetingRoomService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 会议室确定性业务规则：顺序、短路、容量、冲突、权限与幂等。 */
class MeetingRoomServiceTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 17);
    private static final LocalTime TWO = LocalTime.of(14, 0);
    private static final LocalTime THREE = LocalTime.of(15, 0);
    private static final LocalTime FOUR = LocalTime.of(16, 0);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-16T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void preferredHitSkipsFallbackAndSortsByCapacity() {
        MeetingRoomService service = service(new MeetingRoomData(1, List.of(
                new MeetingRoom("room-302", "302", 8, true),
                new MeetingRoom("room-201", "201", 6, true)), List.of()));

        MeetingRoomToolResult result = service.query(List.of(slot(TWO, THREE), slot(THREE, FOUR)), 6);

        assertThat(result.status()).isEqualTo(MeetingRoomStatus.FOUND);
        assertThat(result.attempts()).hasSize(1);
        assertThat(result.attempts().getFirst().rooms()).extracting(RoomView::roomNumber)
                .containsExactly("201", "302");
    }

    @Test
    void emptyPreferredQueriesExplicitFallback() {
        MeetingRoomService service = service(dataWithBooking(TWO, THREE));

        MeetingRoomToolResult result = service.query(List.of(slot(TWO, THREE), slot(THREE, FOUR)), 6);

        assertThat(result.status()).isEqualTo(MeetingRoomStatus.FOUND);
        assertThat(result.attempts()).hasSize(2);
        assertThat(result.attempts().getFirst().status()).isEqualTo(MeetingRoomStatus.EMPTY);
        assertThat(result.attempts().getLast().rooms()).extracting(RoomView::roomNumber).containsExactly("302");
    }

    @Test
    void noExplicitFallbackDoesNotInventAnotherSlot() {
        MeetingRoomService service = service(dataWithBooking(TWO, THREE));

        MeetingRoomToolResult result = service.query(List.of(slot(TWO, THREE)), 6);

        assertThat(result.status()).isEqualTo(MeetingRoomStatus.EMPTY);
        assertThat(result.attempts()).hasSize(1);
    }

    @Test
    void capacityFilterExcludesSmallRoomsAndSortsByRoomNumber() {
        MeetingRoomService service = service(new MeetingRoomData(1, List.of(
                new MeetingRoom("room-101", "101", 4, true),
                new MeetingRoom("room-302", "302", 8, true),
                new MeetingRoom("room-202", "202", 8, true),
                new MeetingRoom("room-201", "201", 6, true)), List.of()));

        MeetingRoomToolResult result = service.query(List.of(slot(TWO, THREE)), 8);

        assertThat(result.attempts().getFirst().rooms()).extracting(RoomView::roomNumber)
                .containsExactly("202", "302");
    }

    @Test
    void adjacentTimeSlotsDoNotConflict() {
        MeetingRoomService service = service(dataWithBooking(TWO, THREE));

        MeetingRoomToolResult result = service.query(List.of(slot(THREE, FOUR)), 6);

        assertThat(result.status()).isEqualTo(MeetingRoomStatus.FOUND);
    }

    @Test
    void bookingIsIdempotentForSameActiveBooking() {
        InMemoryMeetingRoomRepository repository = new InMemoryMeetingRoomRepository(MeetingRoomData.initialData());
        MeetingRoomService service = new MeetingRoomService(repository, CLOCK);

        MeetingRoomToolResult first = service.book("u1", "room-302", slot(TWO, THREE), 6, "call-1");
        MeetingRoomToolResult second = service.book("u1", "room-302", slot(TWO, THREE), 6, "call-2");

        assertThat(first.status()).isEqualTo(MeetingRoomStatus.BOOKED);
        assertThat(second.booking().bookingId()).isEqualTo(first.booking().bookingId());
        assertThat(repository.read().bookings()).hasSize(1);
    }

    @Test
    void canceledBookingCanBeBookedAgainAsNewActiveBooking() {
        InMemoryMeetingRoomRepository repository = new InMemoryMeetingRoomRepository(MeetingRoomData.initialData());
        MeetingRoomService service = new MeetingRoomService(repository, CLOCK);
        String bookingId = service.book("u1", "room-302", slot(TWO, THREE), 6, "call-1").booking().bookingId();
        service.cancel("u1", bookingId);

        MeetingRoomToolResult retry = service.book("u1", "room-302", slot(TWO, THREE), 6, "call-2");

        assertThat(retry.status()).isEqualTo(MeetingRoomStatus.BOOKED);
        assertThat(retry.booking().bookingId()).isNotEqualTo(bookingId);
        assertThat(retry.booking().status()).isEqualTo(BookingStatus.ACTIVE);
    }

    @Test
    void inactiveRoomCannotBeBooked() {
        InMemoryMeetingRoomRepository repository = new InMemoryMeetingRoomRepository(new MeetingRoomData(1,
                List.of(new MeetingRoom("room-302", "302", 8, false)), List.of()));
        MeetingRoomService service = new MeetingRoomService(repository, CLOCK);

        assertThatThrownBy(() -> service.book("u1", "room-302", slot(TWO, THREE), 6, "call-1"))
                .isInstanceOfSatisfying(MeetingRoomException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(MeetingRoomStatus.CONFLICT));
    }

    @Test
    void inactiveRoomCannotBeRescheduled() {
        Booking booking = new Booking("booking-1", "u1", "room-302", DATE, TWO, THREE, 6,
                BookingStatus.ACTIVE, "seed", Instant.EPOCH, Instant.EPOCH);
        MeetingRoomService service = service(new MeetingRoomData(1,
                List.of(new MeetingRoom("room-302", "302", 8, false)), List.of(booking)));

        assertThatThrownBy(() -> service.reschedule("u1", "booking-1", slot(THREE, FOUR)))
                .isInstanceOfSatisfying(MeetingRoomException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(MeetingRoomStatus.CONFLICT));
    }

    @Test
    void bookingConflictDoesNotWrite() {
        InMemoryMeetingRoomRepository repository = new InMemoryMeetingRoomRepository(dataWithBooking(TWO, THREE));
        MeetingRoomService service = new MeetingRoomService(repository, CLOCK);

        assertThatThrownBy(() -> service.book("u2", "room-302", slot(TWO, THREE), 6, "call-2"))
                .isInstanceOfSatisfying(MeetingRoomException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(MeetingRoomStatus.CONFLICT));
        assertThat(repository.read().bookings()).hasSize(1);
    }

    @Test
    void bookingRejectsInsufficientCapacity() {
        MeetingRoomService service = service(MeetingRoomData.initialData());

        assertThatThrownBy(() -> service.book("u1", "room-201", slot(TWO, THREE), 8, "call-1"))
                .isInstanceOfSatisfying(MeetingRoomException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(MeetingRoomStatus.INVALID_ARGUMENT));
    }

    @Test
    void cancelIsIdempotentAndChecksOwnership() {
        InMemoryMeetingRoomRepository repository = new InMemoryMeetingRoomRepository(MeetingRoomData.initialData());
        MeetingRoomService service = new MeetingRoomService(repository, CLOCK);
        String bookingId = service.book("u1", "room-302", slot(TWO, THREE), 6, "call-1").booking().bookingId();

        assertThatThrownBy(() -> service.cancel("u2", bookingId))
                .isInstanceOfSatisfying(MeetingRoomException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(MeetingRoomStatus.FORBIDDEN));
        assertThat(service.cancel("u1", bookingId).status()).isEqualTo(MeetingRoomStatus.CANCELED);
        assertThat(service.cancel("u1", bookingId).status()).isEqualTo(MeetingRoomStatus.CANCELED);
        assertThat(repository.read().bookings()).hasSize(1);
    }

    @Test
    void rescheduleConflictKeepsOriginalBooking() {
        InMemoryMeetingRoomRepository repository = new InMemoryMeetingRoomRepository(MeetingRoomData.initialData());
        MeetingRoomService service = new MeetingRoomService(repository, CLOCK);
        String first = service.book("u1", "room-302", slot(TWO, THREE), 6, "call-1").booking().bookingId();
        service.book("u2", "room-302", slot(THREE, FOUR), 6, "call-2");

        assertThatThrownBy(() -> service.reschedule("u1", first, slot(THREE, FOUR)))
                .isInstanceOfSatisfying(MeetingRoomException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(MeetingRoomStatus.CONFLICT));
        Booking original = repository.read().bookings().stream()
                .filter(booking -> booking.id().equals(first)).findFirst().orElseThrow();
        assertThat(original.startTime()).isEqualTo(TWO);
        assertThat(original.endTime()).isEqualTo(THREE);
    }

    @Test
    void rescheduleSuccessUpdatesOnlyTime() {
        InMemoryMeetingRoomRepository repository = new InMemoryMeetingRoomRepository(MeetingRoomData.initialData());
        MeetingRoomService service = new MeetingRoomService(repository, CLOCK);
        String bookingId = service.book("u1", "room-302", slot(TWO, THREE), 6, "call-1").booking().bookingId();

        MeetingRoomToolResult result = service.reschedule("u1", bookingId, slot(THREE, FOUR));

        assertThat(result.status()).isEqualTo(MeetingRoomStatus.RESCHEDULED);
        assertThat(result.booking().roomId()).isEqualTo("room-302");
        assertThat(result.booking().startTime()).isEqualTo(THREE);
        assertThat(result.booking().endTime()).isEqualTo(FOUR);
    }

    @Test
    void invalidTimeRangeIsRejectedBeforeQuery() {
        MeetingRoomService service = service(MeetingRoomData.initialData());

        assertThatThrownBy(() -> service.query(List.of(slot(THREE, TWO)), 6))
                .isInstanceOfSatisfying(MeetingRoomException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(MeetingRoomStatus.INVALID_ARGUMENT));
    }

    private MeetingRoomService service(MeetingRoomData data) {
        return new MeetingRoomService(new InMemoryMeetingRoomRepository(data), CLOCK);
    }

    private TimeSlot slot(LocalTime start, LocalTime end) {
        return TimeSlot.of(DATE, start, end);
    }

    private MeetingRoomData dataWithBooking(LocalTime start, LocalTime end) {
        Booking booking = new Booking("booking-1", "u1", "room-302", DATE, start, end, 6,
                BookingStatus.ACTIVE, "seed", Instant.EPOCH, Instant.EPOCH);
        return new MeetingRoomData(1, List.of(new MeetingRoom("room-302", "302", 8, true)), List.of(booking));
    }
}
