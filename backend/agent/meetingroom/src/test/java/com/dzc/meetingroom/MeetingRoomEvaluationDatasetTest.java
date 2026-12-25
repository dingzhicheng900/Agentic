package com.dzc.meetingroom;

import com.dzc.meetingroom.dto.MeetingRoomToolResult;
import com.dzc.meetingroom.dto.RoomView;
import com.dzc.meetingroom.enums.BookingStatus;
import com.dzc.meetingroom.exception.MeetingRoomException;
import com.dzc.meetingroom.model.Booking;
import com.dzc.meetingroom.model.MeetingRoom;
import com.dzc.meetingroom.model.TimeSlot;
import com.dzc.meetingroom.repository.MeetingRoomData;
import com.dzc.meetingroom.repository.MeetingRoomRepository;
import com.dzc.meetingroom.service.MeetingRoomService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 冻结的 30 条会议室评测样本：校验语料完整性并回放可确定性的工具契约。 */
class MeetingRoomEvaluationDatasetTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void frozenDatasetIsCompleteAndReplayable() throws Exception {
        JsonNode cases;
        try (InputStream in = getClass().getResourceAsStream("/meetingroom/eval-cases.json")) {
            assertThat(in).isNotNull();
            cases = JSON.readTree(in);
        }

        assertThat(cases.isArray()).isTrue();
        assertThat(cases.size()).isGreaterThanOrEqualTo(30);
        Set<String> ids = new HashSet<>();
        List<String> report = new ArrayList<>();
        int passed = 0;
        int deferredModelEval = 0;

        for (JsonNode testCase : cases) {
            String id = testCase.get("id").asText();
            assertThat(ids.add(id)).as("评测 id 不能重复：%s", id).isTrue();
            assertThat(testCase.get("utterance").asText()).isNotBlank();
            assertThat(testCase.get("expectedStatus").asText()).isNotBlank();

            if (testCase.get("tool").isNull()) {
                deferredModelEval++;
                report.add("DEFERRED_MODEL_EVAL " + id + " -> NEED_INFO");
                continue;
            }

            InMemoryMeetingRoomRepository repository = new InMemoryMeetingRoomRepository(data(testCase));
            MeetingRoomService service = new MeetingRoomService(repository, Clock.systemUTC());
            String actual = execute(service, repository, testCase);
            String expected = testCase.get("expectedStatus").asText();
            assertThat(actual).as("评测 %s", id).isEqualTo(expected);

            if (testCase.has("expectedAttempts")) {
                JsonNode input = testCase.get("input");
                MeetingRoomToolResult result = service.query(slots(input), input.get("minAttendees").asInt());
                assertThat(result.attempts()).as("评测 %s 的查询次数", id)
                        .hasSize(testCase.get("expectedAttempts").asInt());
                if (testCase.has("expectedRoomNumbers")) {
                    List<String> roomNumbers = result.attempts().getLast().rooms().stream()
                            .map(RoomView::roomNumber).toList();
                    assertThat(roomNumbers).as("评测 %s 的房间", id)
                            .containsExactlyElementsOf(strings(testCase.get("expectedRoomNumbers")));
                }
            }
            if (testCase.has("expectedBookingCount")) {
                assertThat(repository.read().bookings()).as("评测 %s 不得自动预订", id)
                        .hasSize(testCase.get("expectedBookingCount").asInt());
            }
            passed++;
            report.add("PASS " + id + " -> " + actual);
        }

        assertThat(passed + deferredModelEval).isEqualTo(cases.size());
        assertThat(deferredModelEval).isEqualTo(5);
        Path reportFile = Path.of("target", "meetingroom-eval-report.txt");
        Files.createDirectories(reportFile.getParent());
        Files.writeString(reportFile, "total=" + cases.size() + ", executed=" + passed + ", passed=" + passed
                + ", deferred_model_eval=" + deferredModelEval + ", failed=0\n"
                + String.join("\n", report) + "\n");
    }

    private String execute(MeetingRoomService service, MeetingRoomRepository repository, JsonNode testCase) {
        String tool = testCase.get("tool").isNull() ? null : testCase.get("tool").asText();
        if (tool == null) {
            return "NEED_INFO";
        }
        JsonNode input = testCase.get("input");
        try {
            return switch (tool) {
                case "query_meeting_rooms" -> service.query(slots(input), input.get("minAttendees").asInt()).status().name();
                case "book_meeting_room" -> {
                    MeetingRoomToolResult first = service.book(input.get("userId").asText(), input.get("roomId").asText(),
                            slot(input), input.get("attendees").asInt(), input.get("operationId").asText());
                    if (testCase.path("repeat").asBoolean(false)) {
                        MeetingRoomToolResult second = service.book(input.get("userId").asText(), input.get("roomId").asText(),
                                slot(input), input.get("attendees").asInt(), input.get("operationId").asText());
                        assertThat(second.booking().bookingId()).isEqualTo(first.booking().bookingId());
                    }
                    yield first.status().name();
                }
                case "cancel_meeting_booking" -> {
                    MeetingRoomToolResult first = service.cancel(input.get("userId").asText(), input.get("bookingId").asText());
                    if (testCase.path("repeat").asBoolean(false)) {
                        service.cancel(input.get("userId").asText(), input.get("bookingId").asText());
                    }
                    yield first.status().name();
                }
                case "reschedule_meeting_booking" -> service.reschedule(input.get("userId").asText(),
                        input.get("bookingId").asText(), slot(input)).status().name();
                default -> throw new IllegalArgumentException("未知评测工具：" + tool);
            };
        } catch (MeetingRoomException e) {
            return e.getStatus().name();
        }
    }

    private MeetingRoomData data(JsonNode testCase) {
        List<MeetingRoom> rooms = new ArrayList<>();
        JsonNode roomsNode = testCase.get("rooms");
        if (roomsNode == null) {
            rooms.addAll(MeetingRoomData.initialData().rooms());
        } else {
            for (JsonNode room : roomsNode) {
                rooms.add(new MeetingRoom(room.get("id").asText(), room.get("roomNumber").asText(),
                        room.get("capacity").asInt(), room.get("active").asBoolean()));
            }
        }
        List<Booking> bookings = new ArrayList<>();
        for (JsonNode booking : testCase.path("setupBookings")) {
            bookings.add(new Booking(booking.get("id").asText(), booking.get("userId").asText(),
                    booking.get("roomId").asText(), LocalDate.parse(booking.get("date").asText()),
                    LocalTime.parse(booking.get("startTime").asText()), LocalTime.parse(booking.get("endTime").asText()),
                    booking.get("attendees").asInt(), BookingStatus.valueOf(booking.get("status").asText()),
                    "eval-seed", Instant.EPOCH, Instant.EPOCH));
        }
        return new MeetingRoomData(1, rooms, bookings);
    }

    private List<TimeSlot> slots(JsonNode input) {
        List<TimeSlot> slots = new ArrayList<>();
        for (JsonNode slot : input.get("slots")) {
            slots.add(TimeSlot.of(LocalDate.parse(slot.get("date").asText()),
                    LocalTime.parse(slot.get("startTime").asText()), LocalTime.parse(slot.get("endTime").asText())));
        }
        return slots;
    }

    private TimeSlot slot(JsonNode input) {
        return TimeSlot.of(LocalDate.parse(input.get("date").asText()),
                LocalTime.parse(input.get("startTime").asText()), LocalTime.parse(input.get("endTime").asText()));
    }

    private List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        for (JsonNode value : array) {
            values.add(value.asText());
        }
        return values;
    }
}
