package com.dzc.meetingroom;

import com.dzc.meetingroom.dto.MeetingRoomToolResult;
import com.dzc.meetingroom.dto.RoomView;
import com.dzc.meetingroom.enums.BookingStatus;
import com.dzc.meetingroom.enums.MeetingRoomStatus;
import com.dzc.meetingroom.model.Booking;
import com.dzc.meetingroom.model.MeetingRoom;
import com.dzc.meetingroom.repository.MeetingRoomData;
import com.dzc.meetingroom.service.MeetingRoomService;
import com.dzc.meetingroom.tool.BookMeetingRoomTool;
import com.dzc.meetingroom.tool.CancelMeetingRoomBookingTool;
import com.dzc.meetingroom.tool.MeetingRoomQueryTool;
import com.dzc.meetingroom.tool.RescheduleMeetingRoomBookingTool;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.message.ContentBlock;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.model.ChatModelBase;
import io.agentscope.core.model.ChatResponse;
import io.agentscope.core.model.ChatUsage;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.ToolSchema;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.harness.agent.HarnessAgent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;
import reactor.core.publisher.Flux;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 真实 Harness + 脚本化模型，记录框架默认的单向继承行为作为对照。
 * webagent 生产装配的双向隔离和续接由 MeetingRoomDelegationTest 验证。
 */
class MeetingRoomHarnessBehaviorTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final LocalDate DATE = LocalDate.of(2026, 12, 17);

    @TempDir(cleanup = CleanupMode.NEVER)
    Path tempDir;

    @Test
    void harnessExecutesQueryToolAndRecordsOrderedAttempts() throws Exception {
        Booking booking = new Booking("booking-1", "u1", "room-302", DATE, LocalTime.of(14, 0),
                LocalTime.of(15, 0), 6, BookingStatus.ACTIVE, "seed", java.time.Instant.EPOCH, java.time.Instant.EPOCH);
        MeetingRoomData data = new MeetingRoomData(1,
                List.of(new MeetingRoom("room-302", "302", 8, true)), List.of(booking));
        MeetingRoomService service = new MeetingRoomService(new InMemoryMeetingRoomRepository(data), Clock.systemUTC());
        ScriptedQueryModel model = new ScriptedQueryModel();
        HarnessAgent agent = harness(model, service);
        try {
            agent.call("查询明天下午 2 点到 3 点，6 人，无房看 3 点到 4 点",
                    RuntimeContext.builder().userId("query-user-" + UUID.randomUUID())
                            .sessionId("query-session-" + UUID.randomUUID()).build()).block();

            MeetingRoomToolResult result = JSON.readValue(model.toolResultJson, MeetingRoomToolResult.class);
            assertThat(result.status()).isEqualTo(MeetingRoomStatus.FOUND);
            assertThat(result.attempts()).hasSize(2);
            assertThat(result.attempts().getFirst().status()).isEqualTo(MeetingRoomStatus.EMPTY);
            assertThat(result.attempts().getLast().rooms()).extracting(RoomView::roomNumber).containsExactly("302");
        } finally {
            agent.close();
        }
    }

    @Test
    void defaultInheritanceLeavesMeetingToolsOnParent() {
        MeetingRoomService service = new MeetingRoomService(
                new InMemoryMeetingRoomRepository(MeetingRoomData.initialData()), Clock.systemUTC());
        HarnessAgent agent = harness(new ScriptedQueryModel(), service);
        try {
            // 反例：把业务工具放进父 Toolkit，子任务的 spec 白名单无法阻止父级直接调用。
            assertThat(agent.getToolkit().getToolNames()).contains(
                    "read_file", "write_file", "execute",
                    "query_meeting_rooms", "book_meeting_room", "cancel_meeting_booking", "reschedule_meeting_booking");
        } finally {
            agent.close();
        }
    }

    @Test
    void spawnedSubagentInheritsUserAndOnlySeesMeetingTools() throws Exception {
        Path workspace = tempDir.resolve("workspace");
        seedSpec(workspace);
        InMemoryMeetingRoomRepository repository = new InMemoryMeetingRoomRepository(MeetingRoomData.initialData());
        MeetingRoomService service = new MeetingRoomService(repository, Clock.systemUTC());
        String userId = "inherited-user-" + UUID.randomUUID();
        ScriptedSpawnModel model = new ScriptedSpawnModel();
        HarnessAgent agent = harness(model, service);
        try {
            agent.call("帮我预订 302 会议室，明天下午 2 点到 3 点，6 人",
                    RuntimeContext.builder().userId(userId).sessionId("parent-session-" + UUID.randomUUID()).build()).block();

            assertThat(repository.read().bookings()).hasSize(1);
            assertThat(repository.read().bookings().getFirst().userId()).isEqualTo(userId);
            assertThat(model.childToolNames).contains(
                    "query_meeting_rooms", "book_meeting_room",
                    "cancel_meeting_booking", "reschedule_meeting_booking");
            assertThat(model.childToolNames).doesNotContain(
                    "execute", "write_file", "edit_file", "read_file", "grep_files", "glob_files", "list_files",
                    "web_search", "web_fetch", "agent_spawn");
        } finally {
            agent.close();
        }
    }

    /** 例：seedSpec(workspace) 把模块 jar 里的母版放到 workspace/subagents，与 webagent 的播种结果同形。 */
    private void seedSpec(Path workspace) throws Exception {
        Path subagents = Files.createDirectories(workspace.resolve("subagents"));
        try (InputStream in = getClass().getResourceAsStream("/prompts/subagents/meeting-room-assistant.md")) {
            assertThat(in).isNotNull();
            Files.copy(in, subagents.resolve("meeting-room-assistant.md"));
        }
    }

    private HarnessAgent harness(ChatModelBase model, MeetingRoomService service) {
        Toolkit toolkit = new Toolkit();
        toolkit.registerAgentTool(new MeetingRoomQueryTool(service));
        toolkit.registerAgentTool(new BookMeetingRoomTool(service));
        toolkit.registerAgentTool(new CancelMeetingRoomBookingTool(service));
        toolkit.registerAgentTool(new RescheduleMeetingRoomBookingTool(service));
        return HarnessAgent.builder()
                .name("meeting-room-test")
                .model(model)
                .toolkit(toolkit)
                .workspace(tempDir.resolve("workspace"))
                .disableSessionPersistence()
                .build();
    }

    private static boolean hasToolResult(List<Msg> messages) {
        return messages.stream().flatMap(message -> message.getContentBlocks(ToolResultBlock.class).stream())
                .findAny().isPresent();
    }

    private static ChatResponse response(String id, ContentBlock block, String finishReason) {
        return ChatResponse.builder()
                .id(id)
                .content(List.of(block))
                .usage(new ChatUsage(0, 0, 0.0))
                .finishReason(finishReason)
                .build();
    }

    private static class ScriptedQueryModel extends ChatModelBase {
        private final List<String> seenToolNames = new CopyOnWriteArrayList<>();
        private volatile String toolResultJson;

        @Override
        public String getModelName() {
            return "scripted-query";
        }

        @Override
        protected Flux<ChatResponse> doStream(List<Msg> messages, List<ToolSchema> tools, GenerateOptions options) {
            seenToolNames.addAll(tools.stream().map(ToolSchema::getName).toList());
            if (!hasToolResult(messages)) {
                Map<String, Object> input = Map.of(
                        "minAttendees", 6,
                        "slots", List.of(
                                Map.of("date", DATE.toString(), "startTime", "14:00", "endTime", "15:00"),
                                Map.of("date", DATE.toString(), "startTime", "15:00", "endTime", "16:00")));
                return Flux.just(response("query-call", new ToolUseBlock("query-1", "query_meeting_rooms", input), "tool_calls"));
            }
            toolResultJson = messages.stream()
                    .flatMap(message -> message.getContentBlocks(ToolResultBlock.class).stream())
                    .map(block -> ((TextBlock) block.getOutput().getFirst()).getText())
                    .findFirst().orElseThrow();
            return Flux.just(response("query-final", TextBlock.builder().text("查询完成").build(), "stop"));
        }
    }

    private static class ScriptedSpawnModel extends ChatModelBase {
        private final List<String> childToolNames = new CopyOnWriteArrayList<>();
        private final AtomicInteger parentCalls = new AtomicInteger();
        private final AtomicInteger childCalls = new AtomicInteger();

        @Override
        public String getModelName() {
            return "scripted-spawn";
        }

        @Override
        protected Flux<ChatResponse> doStream(List<Msg> messages, List<ToolSchema> tools, GenerateOptions options) {
            Set<String> names = tools.stream().map(ToolSchema::getName).collect(Collectors.toSet());
            if (names.contains("book_meeting_room") && !names.contains("agent_spawn")) {
                if (childToolNames.isEmpty()) {
                    childToolNames.addAll(names);
                }
                if (childCalls.incrementAndGet() == 1) {
                    Map<String, Object> input = Map.of(
                            "roomId", "room-302",
                            "date", DATE.toString(),
                            "startTime", "14:00",
                            "endTime", "15:00",
                            "attendees", 6);
                    return Flux.just(response("book-call", new ToolUseBlock("book-1", "book_meeting_room", input), "tool_calls"));
                }
                return Flux.just(response("book-final", TextBlock.builder().text("预订完成").build(), "stop"));
            }
            if (names.contains("agent_spawn")) {
                if (parentCalls.incrementAndGet() == 1) {
                    Map<String, Object> input = Map.of(
                            "agent_id", "meeting-room-assistant",
                            "task", "当前日期 2026-12-16，时区 Asia/Shanghai。帮我预订 302 会议室，明天下午 2 点到 3 点，6 人。",
                            "timeout_seconds", 30);
                    return Flux.just(response("spawn-call", new ToolUseBlock("spawn-1", "agent_spawn", input), "tool_calls"));
                }
                return Flux.just(response("spawn-final", TextBlock.builder().text("子任务完成").build(), "stop"));
            }
            return Flux.error(new IllegalStateException("脚本化模型收到意外工具集合：" + names));
        }
    }
}
