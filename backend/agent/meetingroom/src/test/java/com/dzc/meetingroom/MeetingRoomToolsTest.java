package com.dzc.meetingroom;

import com.dzc.meetingroom.dto.MeetingRoomToolResult;
import com.dzc.meetingroom.enums.BookingStatus;
import com.dzc.meetingroom.enums.MeetingRoomStatus;
import com.dzc.meetingroom.exception.MeetingRoomException;
import com.dzc.meetingroom.dto.TimeSlot;
import com.dzc.meetingroom.repository.MeetingRoomData;
import com.dzc.meetingroom.repository.MeetingRoomRepository;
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
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 工具 Schema、RuntimeContext 用户身份与结构化返回契约。 */
class MeetingRoomToolsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void queryToolReturnsOrderedAttemptsAndStopsAtPreferredHit() throws Exception {
        MeetingRoomService service = new MeetingRoomService(
                new InMemoryMeetingRoomRepository(MeetingRoomData.initialData()), Clock.systemUTC());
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
        MeetingRoomQueryTool tool = new MeetingRoomQueryTool(new MeetingRoomService(
                new InMemoryMeetingRoomRepository(MeetingRoomData.initialData()), Clock.systemUTC()));
        Map<String, Object> input = Map.of(
                "minAttendees", 6,
                "slots", List.of(Map.of("date", "2026-12-17", "startTime", "14:00")));

        MeetingRoomToolResult result = read(tool.callAsync(param(tool.getName(), input, "u1")).block());

        assertThat(result.status()).isEqualTo(MeetingRoomStatus.INVALID_ARGUMENT);
    }

    @Test
    void bookingToolUsesRuntimeUserInsteadOfModelSuppliedUser() throws Exception {
        InMemoryMeetingRoomRepository repository = new InMemoryMeetingRoomRepository(MeetingRoomData.initialData());
        BookMeetingRoomTool tool = new BookMeetingRoomTool(new MeetingRoomService(repository, Clock.systemUTC()));
        Map<String, Object> input = Map.of(
                "roomId", "room-302",
                "date", "2026-12-17",
                "startTime", "14:00",
                "endTime", "15:00",
                "attendees", 6,
                "userId", "attacker");

        MeetingRoomToolResult result = read(tool.callAsync(param(tool.getName(), input, "real-user")).block());

        assertThat(result.status()).isEqualTo(MeetingRoomStatus.BOOKED);
        assertThat(repository.read().bookings().getFirst().getUserId()).isEqualTo("real-user");
    }

    @Test
    void bookingIdempotencyKeyIsScopedBySession() throws Exception {
        InMemoryMeetingRoomRepository repository = new InMemoryMeetingRoomRepository(MeetingRoomData.initialData());
        BookMeetingRoomTool tool = new BookMeetingRoomTool(new MeetingRoomService(repository, Clock.systemUTC()));
        Map<String, Object> firstInput = Map.of(
                "roomId", "room-302", "date", "2026-12-17", "startTime", "14:00", "endTime", "15:00",
                "attendees", 6);
        Map<String, Object> secondInput = Map.of(
                "roomId", "room-302", "date", "2026-12-17", "startTime", "15:00", "endTime", "16:00",
                "attendees", 6);

        read(tool.callAsync(param(tool.getName(), firstInput, "u1", "session-1")).block());
        read(tool.callAsync(param(tool.getName(), secondInput, "u1", "session-2")).block());

        assertThat(repository.read().bookings()).hasSize(2);
    }

    @Test
    void cancelToolRejectsAnotherUsersBooking() throws Exception {
        InMemoryMeetingRoomRepository repository = new InMemoryMeetingRoomRepository(MeetingRoomData.initialData());
        MeetingRoomService service = new MeetingRoomService(repository, Clock.systemUTC());
        String bookingId = service.book("u1", "room-302",
                TimeSlot.of(java.time.LocalDate.of(2026, 12, 17), java.time.LocalTime.of(14, 0),
                        java.time.LocalTime.of(15, 0)), 6, "seed").booking().bookingId();
        CancelMeetingRoomBookingTool tool = new CancelMeetingRoomBookingTool(service);

        MeetingRoomToolResult result = read(tool.callAsync(param(tool.getName(),
                Map.of("bookingId", bookingId), "u2")).block());

        assertThat(result.status()).isEqualTo(MeetingRoomStatus.FORBIDDEN);
        assertThat(repository.read().bookings().getFirst().getStatus()).isEqualTo(BookingStatus.ACTIVE);
    }

    @Test
    void sourceFailureIsNotReportedAsEmpty() throws Exception {
        MeetingRoomRepository repository = mock(MeetingRoomRepository.class);
        when(repository.read()).thenThrow(new MeetingRoomException(MeetingRoomStatus.SOURCE_FAILURE, "磁盘不可读"));
        MeetingRoomQueryTool tool = new MeetingRoomQueryTool(new MeetingRoomService(repository, Clock.systemUTC()));
        Map<String, Object> input = Map.of(
                "minAttendees", 6,
                "slots", List.of(Map.of("date", "2026-12-17", "startTime", "14:00", "endTime", "15:00")));

        MeetingRoomToolResult result = read(tool.callAsync(param(tool.getName(), input, "u1")).block());

        assertThat(result.status()).isEqualTo(MeetingRoomStatus.SOURCE_FAILURE);
        assertThat(result.attempts()).isEmpty();
    }

    @Test
    void allToolSchemasExposeRequiredFields() {
        MeetingRoomService service = new MeetingRoomService(
                new InMemoryMeetingRoomRepository(MeetingRoomData.initialData()), Clock.systemUTC());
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
