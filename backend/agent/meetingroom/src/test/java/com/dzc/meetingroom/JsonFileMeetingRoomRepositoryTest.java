package com.dzc.meetingroom;

import com.dzc.meetingroom.enums.BookingStatus;
import com.dzc.meetingroom.enums.MeetingRoomStatus;
import com.dzc.meetingroom.exception.MeetingRoomException;
import com.dzc.meetingroom.model.Booking;
import com.dzc.meetingroom.model.MeetingRoom;
import com.dzc.meetingroom.model.TimeSlot;
import com.dzc.meetingroom.repository.JsonFileMeetingRoomRepository;
import com.dzc.meetingroom.repository.MeetingRoomData;
import com.dzc.meetingroom.service.MeetingRoomService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** JSON mock 的播种、持久化、损坏保护与并发写。 */
class JsonFileMeetingRoomRepositoryTest {

    @TempDir(cleanup = CleanupMode.NEVER)
    Path tempDir;

    @Test
    void seedsFileOnlyWhenAbsentAndPersistsBookings() throws Exception {
        Path file = tempDir.resolve("meeting-rooms-mock.json");
        JsonFileMeetingRoomRepository repository = new JsonFileMeetingRoomRepository(file);
        assertThat(file).exists();
        assertThat(repository.read().rooms()).hasSize(5);

        MeetingRoomService service = new MeetingRoomService(repository, Clock.systemUTC());
        service.book("u1", "room-302", TimeSlot.of(LocalDate.of(2026, 12, 17),
                LocalTime.of(14, 0), LocalTime.of(15, 0)), 6, "call-1");

        JsonFileMeetingRoomRepository reopened = new JsonFileMeetingRoomRepository(file);
        assertThat(reopened.read().bookings()).hasSize(1);
        assertThat(reopened.read().bookings().getFirst().userId()).isEqualTo("u1");
    }

    @Test
    void corruptFileIsPreservedAndFailsStartup() throws Exception {
        Path file = tempDir.resolve("meeting-rooms-mock.json");
        Files.writeString(file, "{not-json");

        assertThatThrownBy(() -> new JsonFileMeetingRoomRepository(file))
                .isInstanceOf(IllegalStateException.class);
        assertThat(Files.readString(file)).isEqualTo("{not-json");
    }

    @ParameterizedTest
    @MethodSource("invalidDataCases")
    void semanticCorruptionFailsStartupAndPreservesFile(MeetingRoomData data) throws Exception {
        Path file = tempDir.resolve("meeting-rooms-mock.json");
        String json = JsonMapper.builder().build().writeValueAsString(data);
        Files.writeString(file, json);

        assertThatThrownBy(() -> new JsonFileMeetingRoomRepository(file))
                .isInstanceOf(IllegalStateException.class);
        assertThat(Files.readString(file)).isEqualTo(json);
    }

    @Test
    void concurrentBookingsCannotOverlap() throws Exception {
        Path file = tempDir.resolve("meeting-rooms-mock.json");
        MeetingRoomService service = new MeetingRoomService(new JsonFileMeetingRoomRepository(file), Clock.systemUTC());
        TimeSlot slot = TimeSlot.of(LocalDate.of(2026, 12, 17), LocalTime.of(14, 0), LocalTime.of(15, 0));
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Callable<MeetingRoomStatus> first = () -> bookStatus(service, "u1", slot, "call-1");
            Callable<MeetingRoomStatus> second = () -> bookStatus(service, "u2", slot, "call-2");
            Future<MeetingRoomStatus> firstResult = executor.submit(first);
            Future<MeetingRoomStatus> secondResult = executor.submit(second);

            assertThat(List.of(firstResult.get(), secondResult.get()))
                    .containsExactlyInAnyOrder(MeetingRoomStatus.BOOKED, MeetingRoomStatus.CONFLICT);
            JsonFileMeetingRoomRepository reopened = new JsonFileMeetingRoomRepository(file);
            assertThat(reopened.read().bookings()).hasSize(1);
            assertThat(reopened.read().bookings().getFirst().roomId()).isEqualTo("room-302");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void atomicWriteLeavesNoTemporaryFiles() throws Exception {
        Path file = tempDir.resolve("meeting-rooms-mock.json");
        MeetingRoomService service = new MeetingRoomService(new JsonFileMeetingRoomRepository(file), Clock.systemUTC());
        service.book("u1", "room-302", TimeSlot.of(LocalDate.of(2026, 12, 17),
                LocalTime.of(14, 0), LocalTime.of(15, 0)), 6, "call-1");

        try (var files = Files.list(tempDir)) {
            assertThat(files).allMatch(path -> path.getFileName().toString().equals("meeting-rooms-mock.json"));
        }
    }

    private MeetingRoomStatus bookStatus(MeetingRoomService service, String userId, TimeSlot slot, String operationId) {
        try {
            return service.book(userId, "room-302", slot, 6, operationId).status();
        } catch (MeetingRoomException e) {
            return e.getStatus();
        }
    }

    private static Stream<Arguments> invalidDataCases() {
        LocalDate date = LocalDate.of(2026, 12, 17);
        return Stream.of(
                Arguments.of(new MeetingRoomData(1,
                        List.of(new MeetingRoom("room-302", "302", 8, true)),
                        List.of(booking("b1", "u1", "room-999", date, LocalTime.of(14, 0), LocalTime.of(15, 0), 6, "op-1")))),
                Arguments.of(new MeetingRoomData(1,
                        List.of(new MeetingRoom("room-302", "302", 8, true)),
                        List.of(booking("b1", "u1", "room-302", date, LocalTime.of(14, 0), LocalTime.of(15, 0), 0, "op-1")))),
                Arguments.of(new MeetingRoomData(1,
                        List.of(new MeetingRoom("room-302", "302", 8, true)),
                        List.of(
                                booking("b1", "u1", "room-302", date, LocalTime.of(14, 0), LocalTime.of(15, 0), 6, "op-1"),
                                booking("b2", "u1", "room-302", date, LocalTime.of(15, 0), LocalTime.of(16, 0), 6, "op-1")))),
                Arguments.of(new MeetingRoomData(1,
                        List.of(new MeetingRoom("room-302", "302", 8, true)),
                        List.of(
                                booking("b1", "u1", "room-302", date, LocalTime.of(14, 0), LocalTime.of(15, 0), 6, "op-1"),
                                booking("b2", "u2", "room-302", date, LocalTime.of(14, 30), LocalTime.of(15, 30), 6, "op-2")))));
    }

    private static Booking booking(String id, String userId, String roomId, LocalDate date,
                                   LocalTime start, LocalTime end, int attendees, String operationId) {
        return new Booking(id, userId, roomId, date, start, end, attendees, BookingStatus.ACTIVE,
                operationId, java.time.Instant.EPOCH, java.time.Instant.EPOCH);
    }
}
