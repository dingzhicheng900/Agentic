package com.dzc.meetingroom;

import com.dzc.meetingroom.dto.MeetingRoomToolResult;
import com.dzc.meetingroom.dto.TimeSlot;
import com.dzc.meetingroom.dto.request.BookRoomRequest;
import com.dzc.meetingroom.enums.BookingStatus;
import com.dzc.meetingroom.enums.MeetingRoomStatus;
import com.dzc.meetingroom.service.MeetingRoomService;
import com.dzc.meetingroom.tool.BookMeetingRoomTool;
import com.dzc.meetingroom.tool.CancelMeetingRoomBookingTool;
import com.dzc.meetingroom.tool.MeetingRoomQueryTool;
import com.dzc.meetingroom.tool.RescheduleMeetingRoomBookingTool;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.tool.ToolCallParam;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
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

        MeetingRoomToolResult result = read(tool.callAsync(param(tool.getName(), input, "u1")).block());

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

        MeetingRoomToolResult result = read(tool.callAsync(param(tool.getName(), input, "real-user")).block());

        assertThat(result.status()).isEqualTo(MeetingRoomStatus.BOOKED);
        assertThat(fixture.bookings.getFirst().getUserId()).isEqualTo("real-user");
    }

    @Test
    void bookingIdempotencyKeyIsScopedBySession() throws Exception {
        MeetingRoomFixture fixture = new MeetingRoomFixture();
        BookMeetingRoomTool tool = new BookMeetingRoomTool(fixture.service(Clock.systemUTC()));
        Map<String, Object> firstInput = Map.of(
                "roomId", "room-302", "date", "2026-12-17", "startTime", "14:00", "endTime", "15:00",
                "attendees", 6);
        Map<String, Object> secondInput = Map.of(
                "roomId", "room-302", "date", "2026-12-17", "startTime", "15:00", "endTime", "16:00",
                "attendees", 6);

        read(tool.callAsync(param(tool.getName(), firstInput, "u1", "session-1")).block());
        read(tool.callAsync(param(tool.getName(), secondInput, "u1", "session-2")).block());

        assertThat(fixture.bookings).hasSize(2);
    }

    @Test
    void cancelToolRejectsAnotherUsersBooking() throws Exception {
        MeetingRoomFixture fixture = new MeetingRoomFixture();
        MeetingRoomService service = fixture.service(Clock.systemUTC());
        String bookingId = service.book(new BookRoomRequest("u1", "room-302",
                TimeSlot.of(java.time.LocalDate.of(2026, 12, 17), java.time.LocalTime.of(14, 0),
                        java.time.LocalTime.of(15, 0)), 6, "seed")).booking().bookingId();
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
    void allToolSchemasExposeRequiredFields() {
        MeetingRoomService service = new MeetingRoomFixture().service(Clock.systemUTC());
        List<ToolBaseFixture> tools = List.of(
                new ToolBaseFixture(new MeetingRoomQueryTool(service), List.of("minAttendees", "slots")),
                new ToolBaseFixture(new BookMeetingRoomTool(service),
                        List.of("roomId", "date", "startTime", "endTime", "attendees")),
                new ToolBaseFixture(new CancelMeetingRoomBookingTool(service), List.of("bookingId")),
                new ToolBaseFixture(new RescheduleMeetingRoomBookingTool(service),
                        List.of("bookingId", "date", "startTime", "endTime")));

        for (ToolBaseFixture fixture : tools) {
            assertThat(fixture.tool.getParameters()).containsKey("required");
            assertThat((List<?>) fixture.tool.getParameters().get("required"))
                    .isEqualTo(fixture.required);
        }
    }

    private ToolCallParam param(String name, Map<String, Object> input, String userId) {
        return param(name, input, userId, "session-1");
    }

    private ToolCallParam param(String name, Map<String, Object> input, String userId, String sessionId) {
        ToolUseBlock block = new ToolUseBlock("call-1", name, input);
        return ToolCallParam.builder()
                .toolUseBlock(block)
                .input(input)
                .runtimeContext(RuntimeContext.builder().userId(userId).sessionId(sessionId).build())
                .build();
    }

    private MeetingRoomToolResult read(ToolResultBlock block) throws Exception {
        return JSON.readValue(((TextBlock) block.getOutput().getFirst()).getText(), MeetingRoomToolResult.class);
    }

    private record ToolBaseFixture(io.agentscope.core.tool.ToolBase tool, List<String> required) {
    }
}
