package com.dzc.webagent;

import com.dzc.meetingroom.dto.BookingResult;
import com.dzc.meetingroom.dto.BookingResult.Outcome;
import com.dzc.meetingroom.dto.TimeSlot;
import com.dzc.meetingroom.dto.request.BookRoomRequest;
import com.dzc.meetingroom.dto.request.CancelBookingRequest;
import com.dzc.meetingroom.dto.request.RescheduleBookingRequest;
import com.dzc.meetingroom.entity.Booking;
import com.dzc.meetingroom.entity.MeetingRoom;
import com.dzc.meetingroom.enums.BookingStatus;
import com.dzc.meetingroom.enums.MeetingRoomStatus;
import com.dzc.meetingroom.exception.MeetingRoomException;
import com.dzc.meetingroom.mapper.BookingMapper;
import com.dzc.meetingroom.mapper.MeetingRoomMapper;
import com.dzc.meetingroom.service.MeetingRoomService;
import com.dzc.webagent.support.BaseIntegrationTest;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.sql.Connection;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 会议室服务使用真实 PostgreSQL 测试 schema：种子房间、预订落库、幂等、冲突不写、取消与改期。 */
class MeetingRoomIntegrationTest extends BaseIntegrationTest {

    private static final LocalDate DATE = LocalDate.of(2030, 12, 18);
    private static final LocalTime TWO = LocalTime.of(14, 0);
    private static final LocalTime THREE = LocalTime.of(15, 0);
    private static final LocalTime FOUR = LocalTime.of(16, 0);

    @Autowired
    MeetingRoomService service;
    @Autowired
    MeetingRoomMapper roomMapper;
    @Autowired
    BookingMapper bookingMapper;
    @Autowired
    DataSource dataSource;

    @BeforeEach
    void clearBookings() throws Exception {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM meeting_room_bookings");
        }
    }

    @Test
    void springValidatesRequestsBeforeBooking() {
        BookRoomRequest request = new BookRoomRequest("u1", "room-302", TimeSlot.of(DATE, THREE, TWO), 6, null);
        assertThatThrownBy(() -> service.book(request)).isInstanceOf(ConstraintViolationException.class);
        assertThat(bookingMapper.selectAll()).isEmpty();
    }

    @Test
    void readsSeededRooms() {
        List<MeetingRoom> rooms = roomMapper.findAvailable(TimeSlot.of(DATE, TWO, THREE), 1);

        assertThat(rooms).extracting(MeetingRoom::getId)
                .containsExactly("room-101", "room-201", "room-202", "room-302", "room-501");
        assertThat(rooms).filteredOn(room -> room.getId().equals("room-302")).singleElement()
                .satisfies(room -> {
                    assertThat(room.getRoomNumber()).isEqualTo("302");
                    assertThat(room.getCapacity()).isEqualTo(8);
                    assertThat(room.getActive()).isTrue();
                });
        assertThat(bookingMapper.selectAll()).isEmpty();
    }

    @Test
    void bookPersistsAndIsIdempotent() {
        TimeSlot slot = TimeSlot.of(DATE, TWO, THREE);

        BookingResult first = service.book(new BookRoomRequest("u1", "room-302", slot, 6, "op-1"));
        BookingResult second = service.book(new BookRoomRequest("u1", "room-302", slot, 6, "op-2"));

        assertThat(first.outcome()).isEqualTo(Outcome.CREATED);
        assertThat(second.booking().bookingId()).isEqualTo(first.booking().bookingId());
        assertThat(second.outcome()).isEqualTo(Outcome.ALREADY_BOOKED);
        assertThat(bookingMapper.selectAll()).singleElement().satisfies(booking -> {
            assertThat(booking.getUserId()).isEqualTo("u1");
            assertThat(booking.getRoomId()).isEqualTo("room-302");
            assertThat(booking.getBookingDate()).isEqualTo(DATE);
            assertThat(booking.getStartTime()).isEqualTo(TWO);
            assertThat(booking.getEndTime()).isEqualTo(THREE);
            assertThat(booking.getAttendees()).isEqualTo(6);
            assertThat(booking.getStatus()).isEqualTo(BookingStatus.ACTIVE);
            assertThat(booking.getCreatedAt()).isPositive();
            assertThat(booking.getUpdatedAt()).isEqualTo(booking.getCreatedAt());
        });
    }

    @Test
    void conflictDoesNotWriteAndCancelReschedulePersist() {
        TimeSlot slot = TimeSlot.of(DATE, TWO, THREE);
        BookRoomRequest request = new BookRoomRequest("u1", "room-302", slot, 6, "op-1");
        String bookingId = service.book(request).booking().bookingId();

        assertThatThrownBy(() -> service.book(new BookRoomRequest("u2", "room-302", slot, 6, "op-2")))
                .isInstanceOfSatisfying(MeetingRoomException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(MeetingRoomStatus.CONFLICT));
        assertThat(bookingMapper.selectAll()).hasSize(1);

        RescheduleBookingRequest change = new RescheduleBookingRequest("u1", bookingId, TimeSlot.of(DATE, THREE, FOUR));
        assertThat(service.reschedule(change).outcome()).isEqualTo(Outcome.RESCHEDULED);
        Booking rescheduled = bookingMapper.selectAll().getFirst();
        assertThat(rescheduled.getStartTime()).isEqualTo(THREE);
        assertThat(rescheduled.getEndTime()).isEqualTo(FOUR);

        assertThat(service.cancel(new CancelBookingRequest("u1", bookingId)).outcome()).isEqualTo(Outcome.CANCELED);
        assertThat(bookingMapper.selectAll().getFirst().getStatus()).isEqualTo(BookingStatus.CANCELED);
    }

    @Test
    void availabilityUsesHalfOpenSlotsAndIgnoresCanceledBookings() {
        BookRoomRequest request = new BookRoomRequest("u1", "room-202", TimeSlot.of(DATE, TWO, THREE), 6, "op-1");
        String id = service.book(request).booking().bookingId();
        TimeSlot overlap = TimeSlot.of(DATE, TWO.plusMinutes(30), FOUR);
        assertThat(roomMapper.findAvailable(overlap, 6)).extracting(MeetingRoom::getRoomNumber)
                .containsExactly("201", "302", "501");
        assertThat(roomMapper.findAvailable(TimeSlot.of(DATE, THREE, FOUR), 8)).extracting(MeetingRoom::getRoomNumber)
                .containsExactly("202", "302", "501");

        service.reschedule(new RescheduleBookingRequest("u1", id, overlap));
        assertThatThrownBy(() -> service.book(new BookRoomRequest("u2", "room-202", TimeSlot.of(DATE, TWO, THREE), 6, "op-2")))
                .isInstanceOfSatisfying(MeetingRoomException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(MeetingRoomStatus.CONFLICT));
        service.cancel(new CancelBookingRequest("u1", id));
        assertThat(roomMapper.findAvailable(overlap, 8)).extracting(MeetingRoom::getRoomNumber)
                .containsExactly("202", "302", "501");
    }

    @Test
    void concurrentBookingsForTheSameRoomHaveOneWinner() throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<MeetingRoomStatus> first = executor.submit(() -> attemptBooking(start, "u1"));
            Future<MeetingRoomStatus> second = executor.submit(() -> attemptBooking(start, "u2"));
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(MeetingRoomStatus.BOOKED, MeetingRoomStatus.CONFLICT);
        }
        assertThat(bookingMapper.selectAll()).hasSize(1);
    }

    private MeetingRoomStatus attemptBooking(CyclicBarrier start, String user) throws Exception {
        start.await(5, TimeUnit.SECONDS);
        try {
            BookingResult result = service.book(new BookRoomRequest(user, "room-302", TimeSlot.of(DATE, TWO, THREE), 6, null));
            assertThat(result.outcome()).isEqualTo(Outcome.CREATED);
            return MeetingRoomStatus.BOOKED;
        } catch (MeetingRoomException error) {
            return error.getStatus();
        }
    }

    @Test
    void lockingOneRoomDoesNotBlockBookingAnotherRoom() throws Exception {
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
             Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            try {
                statement.execute("SELECT id FROM meeting_rooms WHERE id = 'room-302' FOR UPDATE");
                Future<BookingResult> other = executor.submit(() ->
                        service.book(new BookRoomRequest("u1", "room-201", TimeSlot.of(DATE, TWO, THREE), 6, null)));
                assertThat(other.get(5, TimeUnit.SECONDS).outcome()).isEqualTo(Outcome.CREATED);
            } finally {
                connection.rollback();
            }
        }
    }
}
