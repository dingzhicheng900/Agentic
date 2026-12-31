package com.dzc.meetingroom;

import com.dzc.meetingroom.dto.RoomView;
import com.dzc.meetingroom.entity.Booking;
import com.dzc.meetingroom.entity.MeetingRoom;
import com.dzc.meetingroom.enums.BookingStatus;
import com.dzc.meetingroom.service.MeetingRoomService;
import com.dzc.meetingroom.tool.BookMeetingRoomTool;
import com.dzc.meetingroom.tool.CancelMeetingRoomBookingTool;
import com.dzc.meetingroom.tool.MeetingRoomQueryTool;
import com.dzc.meetingroom.tool.MeetingRoomToolResult;
import com.dzc.meetingroom.tool.RescheduleMeetingRoomBookingTool;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.tool.ToolBase;
import io.agentscope.core.tool.ToolCallParam;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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

            MeetingRoomFixture fixture = fixture(testCase);
            MeetingRoomService service = fixture.service(Clock.systemUTC());
            MeetingRoomToolResult result = execute(service, testCase);
            String actual = result.status().name();
            assertThat(actual).as("评测 %s", id).isEqualTo(testCase.get("expectedStatus").asText());
            if (testCase.path("repeat").asBoolean(false)) {
                MeetingRoomToolResult repeated = execute(service, testCase);
                assertThat(repeated.status()).isEqualTo(result.status());
                assertThat(repeated.booking()).isEqualTo(result.booking());
            }

            if (testCase.has("expectedAttempts")) {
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
                assertThat(fixture.bookings).as("评测 %s 不得自动预订", id)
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

    private MeetingRoomToolResult execute(MeetingRoomService service, JsonNode testCase) throws Exception {
        String name = testCase.get("tool").asText();
        ToolBase tool = switch (name) {
            case "query_meeting_rooms" -> new MeetingRoomQueryTool(service);
            case "book_meeting_room" -> new BookMeetingRoomTool(service);
            case "cancel_meeting_booking" -> new CancelMeetingRoomBookingTool(service);
            case "reschedule_meeting_booking" -> new RescheduleMeetingRoomBookingTool(service);
            default -> throw new IllegalArgumentException("未知评测工具：" + name);
        };
        Map<String, Object> input = JSON.convertValue(testCase.get("input"), new TypeReference<>() {});
        String userId = (String) input.remove("userId");
        input.remove("operationId");
        ToolCallParam param = ToolCallParam.builder()
                .toolUseBlock(new ToolUseBlock(testCase.get("id").asText(), name, input))
                .input(input)
                .runtimeContext(RuntimeContext.builder().userId(userId).sessionId("eval").build())
                .build();
        ToolResultBlock block = tool.callAsync(param).block();
        return JSON.readValue(((TextBlock) block.getOutput().getFirst()).getText(), MeetingRoomToolResult.class);
    }

    private MeetingRoomFixture fixture(JsonNode testCase) {
        List<MeetingRoom> rooms = new ArrayList<>();
        JsonNode roomsNode = testCase.get("rooms");
        if (roomsNode == null) {
            rooms.addAll(MeetingRoomFixture.defaultRooms());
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
                    "eval-seed", 0L, 0L));
        }
        return new MeetingRoomFixture(rooms, bookings);
    }

    private List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        for (JsonNode value : array) {
            values.add(value.asText());
        }
        return values;
    }
}
