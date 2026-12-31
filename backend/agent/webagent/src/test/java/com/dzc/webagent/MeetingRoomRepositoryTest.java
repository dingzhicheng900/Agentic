package com.dzc.webagent;

import com.dzc.meetingroom.dto.MeetingRoomToolResult;
import com.dzc.meetingroom.enums.BookingStatus;
import com.dzc.meetingroom.enums.MeetingRoomStatus;
import com.dzc.meetingroom.exception.MeetingRoomException;
import com.dzc.meetingroom.entity.Booking;
import com.dzc.meetingroom.entity.MeetingRoom;
import com.dzc.meetingroom.dto.TimeSlot;
import com.dzc.meetingroom.repository.MeetingRoomData;
import com.dzc.meetingroom.repository.MeetingRoomRepository;
import com.dzc.meetingroom.service.MeetingRoomService;
import com.dzc.webagent.support.BaseIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 会议室 PostgreSQL 仓库跑真实测试 schema：种子房间、预订落库、幂等、冲突不写、取消与改期。 */
class MeetingRoomRepositoryTest extends BaseIntegrationTest {

    private static final LocalDate DATE = LocalDate.of(2030, 12, 18);
    private static final LocalTime TWO = LocalTime.of(14, 0);
    private static final LocalTime THREE = LocalTime.of(15, 0);
    private static final LocalTime FOUR = LocalTime.of(16, 0);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2029-12-17T00:00:00Z"), ZoneOffset.UTC);

    @Autowired
    MeetingRoomRepository repository;
    @Autowired
    DataSource dataSource;

    @BeforeEach
    void clearBookings() throws Exception {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM meeting_room_bookings");
        }
    }

    @Test
    void readsSeededRooms() {
        MeetingRoomData data = repository.read();

        assertThat(data.rooms()).extracting(MeetingRoom::getId)
                .containsExactly("room-101", "room-201", "room-202", "room-302", "room-501");
        assertThat(data.rooms()).filteredOn(room -> room.getId().equals("room-302")).singleElement()
                .satisfies(room -> {
                    assertThat(room.getRoomNumber()).isEqualTo("302");
                    assertThat(room.getCapacity()).isEqualTo(8);
                    assertThat(room.getActive()).isTrue();
                });
        assertThat(data.bookings()).isEmpty();
    }

    @Test
    void bookPersistsAndIsIdempotent() {
        MeetingRoomService service = new MeetingRoomService(repository, CLOCK);
        TimeSlot slot = TimeSlot.of(DATE, TWO, THREE);

        MeetingRoomToolResult first = service.book("u1", "room-302", slot, 6, "op-1");
        MeetingRoomToolResult second = service.book("u1", "room-302", slot, 6, "op-2");

        assertThat(first.status()).isEqualTo(MeetingRoomStatus.BOOKED);
        assertThat(second.booking().bookingId()).isEqualTo(first.booking().bookingId());
        assertThat(second.message()).isEqualTo("该预订已存在");
        assertThat(repository.read().bookings()).singleElement().satisfies(booking -> {
            assertThat(booking.getUserId()).isEqualTo("u1");
            assertThat(booking.getRoomId()).isEqualTo("room-302");
            assertThat(booking.getBookingDate()).isEqualTo(DATE);
            assertThat(booking.getStartTime()).isEqualTo(TWO);
            assertThat(booking.getEndTime()).isEqualTo(THREE);
            assertThat(booking.getAttendees()).isEqualTo(6);
            assertThat(booking.getStatus()).isEqualTo(BookingStatus.ACTIVE);
            assertThat(booking.getCreatedAt()).isEqualTo(CLOCK.millis());
            assertThat(booking.getUpdatedAt()).isEqualTo(CLOCK.millis());
        });
    }

    @Test
    void conflictDoesNotWriteAndCancelReschedulePersist() {
        MeetingRoomService service = new MeetingRoomService(repository, CLOCK);
        TimeSlot slot = TimeSlot.of(DATE, TWO, THREE);
        String bookingId = service.book("u1", "room-302", slot, 6, "op-1").booking().bookingId();

        assertThatThrownBy(() -> service.book("u2", "room-302", slot, 6, "op-2"))
                .isInstanceOfSatisfying(MeetingRoomException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(MeetingRoomStatus.CONFLICT));
        assertThat(repository.read().bookings()).hasSize(1);

        assertThat(service.reschedule("u1", bookingId, TimeSlot.of(DATE, THREE, FOUR)).status())
                .isEqualTo(MeetingRoomStatus.RESCHEDULED);
        Booking rescheduled = repository.read().bookings().getFirst();
        assertThat(rescheduled.getStartTime()).isEqualTo(THREE);
        assertThat(rescheduled.getEndTime()).isEqualTo(FOUR);

        assertThat(service.cancel("u1", bookingId).status()).isEqualTo(MeetingRoomStatus.CANCELED);
        assertThat(repository.read().bookings().getFirst().getStatus()).isEqualTo(BookingStatus.CANCELED);
    }
}
