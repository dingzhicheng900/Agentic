package com.dzc.meetingroom.tool;

import com.dzc.meetingroom.MeetingRoomFixture;
import com.dzc.meetingroom.dto.TimeSlot;
import com.dzc.meetingroom.dto.request.BookRoomRequest;
import com.dzc.meetingroom.enums.BookingStatus;
import com.dzc.meetingroom.enums.MeetingRoomStatus;
import com.dzc.meetingroom.service.MeetingRoomService;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.tool.ToolBase;
import io.agentscope.core.tool.ToolCallParam;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;

import java.io.InputStream;
import java.time.Clock;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 工具 Schema、RuntimeContext 用户身份与结构化返回契约。 */
class MeetingRoomToolsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void queryToolReturnsOrderedAttemptsAndStopsAtPreferredHit() throws Exception {
        MeetingRoomService service = new MeetingRoomFixture().service(Clock.systemUTC());
        MeetingRoomQueryTool tool = new MeetingRoomQueryTool(service);
        Map<String, Object> input = Map.of(
                "minAttendees", 6,
                "slots", List.of(
                        Map.of("date", "2026-12-17", "startTime", "14:00", "endTime", "15:00"),
                        Map.of("date", "2026-12-17", "startTime", "15:00", "endTime", "16:00")));

        ToolResultBlock block = tool.callAsync(param(tool.getName(), input, "u1")).block();
        JsonNode output = JSON.readTree(outputText(block));
        assertThat(output.propertyNames()).containsExactlyInAnyOrder("status", "message", "attempts", "booking");
        JsonNode attempt = output.at("/attempts/0");
        assertThat(attempt.propertyNames()).containsExactlyInAnyOrder("slot", "status", "rooms");
        assertThat(attempt.get("slot").propertyNames()).containsExactlyInAnyOrder("date", "startTime", "endTime");
        assertThat(attempt.at("/rooms/0").propertyNames()).containsExactlyInAnyOrder("roomId", "roomNumber", "capacity");

        MeetingRoomToolResult result = read(block);
        assertThat(result.status()).isEqualTo(MeetingRoomStatus.FOUND);
        assertThat(result.attempts()).hasSize(1);
        assertThat(result.attempts().getFirst().slot().startTime().toString()).isEqualTo("14:00");
    }

    @Test
    void queryToolRejectsMissingEndTime() throws Exception {
        MeetingRoomQueryTool tool = new MeetingRoomQueryTool(new MeetingRoomFixture().service(Clock.systemUTC()));
        Map<String, Object> input = Map.of(
                "minAttendees", 6,
                "slots", List.of(Map.of("date", "2026-12-17", "startTime", "14:00")));

        MeetingRoomToolResult result = read(tool.callAsync(param(tool.getName(), input, "u1")).block());

        assertThat(result.status()).isEqualTo(MeetingRoomStatus.INVALID_ARGUMENT);
    }

    @Test
    void bookingToolUsesRuntimeUserInsteadOfModelSuppliedUser() throws Exception {
        MeetingRoomFixture fixture = new MeetingRoomFixture();
        BookMeetingRoomTool tool = new BookMeetingRoomTool(fixture.service(Clock.systemUTC()));
        Map<String, Object> input = Map.of(
                "roomId", "room-302",
                "date", "2026-12-17",
                "startTime", "14:00",
                "endTime", "15:00",
                "attendees", 6,
                "userId", "attacker");

        ToolResultBlock block = tool.callAsync(param(tool.getName(), input, "real-user")).block();
        JsonNode booking = JSON.readTree(outputText(block)).get("booking");
        assertThat(booking.propertyNames()).containsExactlyInAnyOrder("bookingId", "roomId", "roomNumber",
                "capacity", "date", "startTime", "endTime", "attendees", "status");
        MeetingRoomToolResult result = read(block);
        assertThat(result.status()).isEqualTo(MeetingRoomStatus.BOOKED);
        assertThat(fixture.bookings.getFirst().getUserId()).isEqualTo("real-user");
    }

    @Test
    void adjacentSlotsCreateSeparateBookings() throws Exception {
        MeetingRoomFixture fixture = new MeetingRoomFixture();
        BookMeetingRoomTool tool = new BookMeetingRoomTool(fixture.service(Clock.systemUTC()));
        Map<String, Object> firstInput = Map.of(
                "roomId", "room-302", "date", "2026-12-17", "startTime", "14:00", "endTime", "15:00",
                "attendees", 6);
        Map<String, Object> secondInput = Map.of(
                "roomId", "room-302", "date", "2026-12-17", "startTime", "15:00", "endTime", "16:00",
                "attendees", 6);

        read(tool.callAsync(param(tool.getName(), firstInput, "u1")).block());
        read(tool.callAsync(param(tool.getName(), secondInput, "u1")).block());

        assertThat(fixture.bookings).hasSize(2);
    }

    @Test
    void cancelToolRejectsAnotherUsersBooking() throws Exception {
        MeetingRoomFixture fixture = new MeetingRoomFixture();
        MeetingRoomService service = fixture.service(Clock.systemUTC());
        String bookingId = service.book(new BookRoomRequest("u1", "room-302",
                new TimeSlot(java.time.LocalDate.of(2026, 12, 17), java.time.LocalTime.of(14, 0),
                        java.time.LocalTime.of(15, 0)), 6)).booking().bookingId();
        CancelMeetingRoomBookingTool tool = new CancelMeetingRoomBookingTool(service);

        MeetingRoomToolResult result = read(tool.callAsync(param(tool.getName(),
                Map.of("bookingId", bookingId), "u2")).block());

        assertThat(result.status()).isEqualTo(MeetingRoomStatus.FORBIDDEN);
        assertThat(fixture.bookings.getFirst().getStatus()).isEqualTo(BookingStatus.ACTIVE);
    }

    @Test
    void sourceFailureIsNotReportedAsEmpty() throws Exception {
        MeetingRoomService service = mock(MeetingRoomService.class);
        when(service.query(any())).thenThrow(new DataAccessResourceFailureException("内部连接信息"));
        MeetingRoomQueryTool tool = new MeetingRoomQueryTool(service);
        Map<String, Object> input = Map.of(
                "minAttendees", 6,
                "slots", List.of(Map.of("date", "2026-12-17", "startTime", "14:00", "endTime", "15:00")));

        MeetingRoomToolResult result = read(tool.callAsync(param(tool.getName(), input, "u1")).block());

        assertThat(result.status()).isEqualTo(MeetingRoomStatus.SOURCE_FAILURE);
        assertThat(result.message()).doesNotContain("内部连接信息");
        assertThat(result.attempts()).isEmpty();
    }

    @Test
    void fractionalAndOverflowingHeadcountsCannotBeTruncated() throws Exception {
        MeetingRoomQueryTool tool = new MeetingRoomQueryTool(new MeetingRoomFixture().service(Clock.systemUTC()));
        List<Map<String, String>> slots = List.of(
                Map.of("date", "2026-12-17", "startTime", "14:00", "endTime", "15:00"));
        for (Number count : List.of(6.7, 4294967302L, 0)) {
            Map<String, Object> input = Map.of("minAttendees", count, "slots", slots);
            MeetingRoomToolResult result = read(tool.callAsync(param(tool.getName(), input, "u1")).block());
            assertThat(result.status()).isEqualTo(MeetingRoomStatus.INVALID_ARGUMENT);
        }
        Map<String, Object> input = Map.of("minAttendees", 6.0, "slots", slots);
        assertThat(read(tool.callAsync(param(tool.getName(), input, "u1")).block()).status())
                .isEqualTo(MeetingRoomStatus.FOUND);
    }

    @Test
    void missingIdentityAndDuplicateBookingKeepToolContract() throws Exception {
        MeetingRoomFixture fixture = new MeetingRoomFixture();
        BookMeetingRoomTool tool = new BookMeetingRoomTool(fixture.service(Clock.systemUTC()));
        Map<String, Object> input = Map.of("roomId", "room-302", "attendees", 6, "userId", "untrusted",
                "date", "2026-12-17", "startTime", "14:00", "endTime", "15:00");

        assertThat(read(tool.callAsync(param(tool.getName(), input, " ")).block()).status())
                .isEqualTo(MeetingRoomStatus.FORBIDDEN);
        assertThat(fixture.bookings).isEmpty();

        MeetingRoomToolResult created = read(tool.callAsync(param(tool.getName(), input, "u1")).block());
        MeetingRoomToolResult retry = read(tool.callAsync(param(tool.getName(), input, "u1")).block());
        assertThat(created.message()).isEqualTo("预订成功");
        assertThat(retry.message()).isEqualTo("该预订已存在");
        assertThat(retry.booking()).isEqualTo(created.booking());
        assertThat(fixture.bookings).hasSize(1);
    }

    @Test
    void inputSchemasMatchPublishedToolContracts() throws Exception {
        MeetingRoomService service = new MeetingRoomFixture().service(Clock.systemUTC());
        List<ToolBase> tools = List.of(new MeetingRoomQueryTool(service), new BookMeetingRoomTool(service),
                new CancelMeetingRoomBookingTool(service), new RescheduleMeetingRoomBookingTool(service));
        Map<String, Object> schemas = new LinkedHashMap<>();
        for (ToolBase tool : tools) {
            schemas.put(tool.getName(), tool.getParameters());
        }
        try (InputStream input = getClass().getResourceAsStream("/meetingroom/tool-schemas.json")) {
            assertThat(input).isNotNull();
            JsonNode actual = JSON.valueToTree(schemas);
            JsonNode expected = JSON.readTree(input);
            sortRequiredFields(actual);
            sortRequiredFields(expected);
            assertThat(actual).isEqualTo(expected);
        }
    }

    // 只忽略 required 的排列顺序，其他数组仍按快照逐项比较。
    private static void sortRequiredFields(JsonNode schema) {
        for (JsonNode required : schema.findValues("required")) {
            ArrayNode fields = (ArrayNode) required;
            List<JsonNode> sorted = fields.valueStream().sorted(Comparator.comparing(JsonNode::stringValue)).toList();
            fields.removeAll().addAll(sorted);
        }
    }

    @Test
    void outputSchemaMatchesPublishedResultContract() throws Exception {
        try (InputStream input = getClass().getResourceAsStream("/meetingroom/tool-result-schema.json")) {
            assertThat(input).isNotNull();
            JsonNode actual = JSON.valueToTree(ToolSchemas.of(MeetingRoomToolResult.class));
            assertThat(actual).isEqualTo(JSON.readTree(input));
        }
    }

    private ToolCallParam param(String name, Map<String, Object> input, String userId) {
        ToolUseBlock block = new ToolUseBlock("call-1", name, input);
        return ToolCallParam.builder()
                .toolUseBlock(block)
                .input(input)
                .runtimeContext(RuntimeContext.builder().userId(userId).sessionId("session-1").build())
                .build();
    }

    private MeetingRoomToolResult read(ToolResultBlock block) throws Exception {
        return JSON.readValue(outputText(block), MeetingRoomToolResult.class);
    }

    private static String outputText(ToolResultBlock block) {
        return ((TextBlock) block.getOutput().getFirst()).getText();
    }
}
