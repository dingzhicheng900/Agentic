package com.dzc.webagent.config;

import com.dzc.a2a.nacos.discovery.NacosAgentCatalog;
import com.dzc.meetingroom.entity.Booking;
import com.dzc.meetingroom.entity.MeetingRoom;
import com.dzc.meetingroom.mapper.BookingMapper;
import com.dzc.meetingroom.mapper.MeetingRoomMapper;
import com.dzc.meetingroom.tool.MeetingRoomToolResult;
import com.dzc.webagent.observability.AgentMetricsMiddleware;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.agui.event.AguiEvent;
import io.agentscope.core.agui.model.AguiMessage;
import io.agentscope.core.agui.model.RunAgentInput;
import io.agentscope.core.agui.processor.AguiRequestProcessor;
import io.agentscope.core.agui.runtime.AguiRuntimeContextRequest;
import io.agentscope.core.message.ContentBlock;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.model.ChatModelBase;
import io.agentscope.core.model.ChatResponse;
import io.agentscope.core.model.ChatUsage;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.ToolSchema;
import io.agentscope.harness.agent.HarnessAgent;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import reactor.core.publisher.Flux;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 走生产装配和真实 Harness，脚本模型只根据实际收到的历史选房，不在父任务里补传查询结果。 */
@ResourceLock(Resources.SYSTEM_PROPERTIES)
class MeetingRoomDelegationTest {
    private static final Set<String> TOOLS = Set.of("query_meeting_rooms", "book_meeting_room",
            "cancel_meeting_booking", "reschedule_meeting_booking");
    private static final String FIRST = "明天下午两点，6 人，只查空房";
    private static final String END = "到三点";
    private static final String BOOK = "就订第二个";

    @TempDir(cleanup = CleanupMode.NEVER)
    Path dir;
    private final AgentConfig config = new AgentConfig();
    private final ScriptedModel model = new ScriptedModel();
    private final AgentMetricsMiddleware metrics = new AgentMetricsMiddleware(new SimpleMeterRegistry());
    private String previousHome;
    private final MeetingRoomMapper roomMapper = mock(MeetingRoomMapper.class);
    private final BookingMapper bookingMapper = mock(BookingMapper.class);
    private final List<Booking> bookings = new CopyOnWriteArrayList<>();
    private MeetingRoomAssistant assistant;
    private HarnessAgent parent;
    private AguiRequestProcessor processor;

    @BeforeEach
    void setup() {
        previousHome = System.setProperty("agentscope.state.home", dir.resolve("state").toString());
        MeetingRoom second = new MeetingRoom("room-202", "202", 8, true);
        when(roomMapper.findAvailable(any(), eq(6))).thenReturn(List.of(
                new MeetingRoom("room-201", "201", 6, true), second,
                new MeetingRoom("room-302", "302", 8, true), new MeetingRoom("room-501", "501", 12, true)));
        when(roomMapper.lockById("room-202")).thenReturn(second);
        when(bookingMapper.insert(any(Booking.class))).thenAnswer(call -> {
            bookings.add(call.getArgument(0));
            return 1;
        });
        start();
    }

    private void start() {
        assistant = config.meetingRoomAssistant(model, dir.toString(), metrics,
                config.meetingRoomService(roomMapper, bookingMapper));
        var catalog = config.a2uiCatalog();
        // 未配 NACOS_SERVER_ADDR：委派链路关闭，a2a_delegate 不注册（HTTP 客户端由调用方持有并关闭）
        try (HttpClient unused = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
                .followRedirects(HttpClient.Redirect.NEVER).build()) {
            parent = config.harnessAgent(model, dir.toString(), config.a2uiValidator(catalog), catalog, metrics,
                    assistant, new NacosAgentCatalog(null, ""), unused);
        }
        processor = config.aguiRequestProcessor(parent, config.aguiAdapterConfig());
    }

    @AfterEach
    void tearDown() {
        try {
            if (parent != null) parent.close();
            if (assistant != null) assistant.close();
        } finally {
            if (previousHome == null) System.clearProperty("agentscope.state.home");
            else System.setProperty("agentscope.state.home", previousHome);
        }
    }

    @Test
    void parentCannotExecuteMeetingToolsAndOtherChildrenDoNotInheritThem() {
        turn("u1", "s1", "直接调用预订工具");
        assertThat(model.childTools).isEmpty();
        assertThat(bookings).isEmpty();
        var context = RuntimeContext.builder().userId("u1").sessionId("s1").build();
        for (String id : List.of("general-purpose", "researcher")) {
            try (var sibling = (HarnessAgent) parent.getSubagentAgentManager().createAgent(id, context)) {
                assertThat(sibling.getToolkit().getToolNames()).doesNotContainAnyElementsOf(TOOLS);
            }
        }
    }

    @Test
    void repeatedSpawnResumesAfterRestartAndBooksFromOriginalOrderedToolResult() {
        assertThat(parent.getToolkit().getToolNames()).contains("ask_user", "render_a2ui", "read_file")
                .doesNotContainAnyElementsOf(TOOLS);
        turn("u1", "s1", FIRST);
        assertThat(model.lastResult).contains("NEED_INFO");
        turn("u1", "s1", END);
        assertThat(model.lastResult).contains("201、202、302、501").doesNotContain("room-202");
        assertThat(bookings).isEmpty();
        // 保留状态目录，重建父子实例。第三轮只能靠恢复的子会话拿到原始 roomId。
        parent.close();
        assistant.close();
        start();
        turn("u1", "s1", BOOK);
        assertThat(model.lastResult).contains("预订成功");
        assertThat(bookings).singleElement().satisfies(booking -> {
            assertThat(booking.getUserId()).isEqualTo("u1");
            assertThat(booking.getRoomId()).isEqualTo("room-202");
            assertThat(booking.getAttendees()).isEqualTo(6);
        });
        assertThat(model.childTools).allSatisfy(names -> assertThat(names).isEqualTo(TOOLS));
        assertThat(model.parentTools).allSatisfy(names -> assertThat(names).doesNotContainAnyElementsOf(TOOLS));
    }

    @Test
    void isolatesUsersAndSessionsAndClearsOnlyDeletedConversation() {
        turn("u1", "s1", FIRST);
        turn("u1", "s2", END);
        assertThat(model.lastResult).contains("缺少前文");
        turn("u2", "s1", END);
        assertThat(model.lastResult).contains("缺少前文");
        turn("u1", "s2", FIRST);
        assistant.clearContext("u1", "s1");
        turn("u1", "s1", END);
        assertThat(model.lastResult).contains("缺少前文");
        turn("u1", "s2", END);
        assertThat(model.lastResult).contains("201、202、302、501");
    }

    @Test
    void refusesForeignSendAndResumesWithOwnKey() {
        turn("u1", "s1", FIRST);
        String receipt = JsonMapper.builder().build().readValue(model.lastResult, String.class);
        model.sendKey = receipt.lines().findFirst().orElseThrow().replace("agent_key: ", "");
        turn("u1", "s2", END);
        assertThat(model.lastResult).contains("不属于当前会话");
        turn("u1", "s1", END);
        assertThat(model.lastResult).contains("201、202、302、501");
    }

    private void turn(String user, String session, String text) {
        model.lastResult = "";
        String id = UUID.randomUUID().toString();
        var input = new RunAgentInput(session, id, List.of(AguiMessage.userMessage(id, text)),
                List.of(), List.of(), Map.of(), Map.of());
        var request = AguiRuntimeContextRequest.<String>builder()
                .input(input).transport(AguiRuntimeContextRequest.Transport.CUSTOM).nativeRequest(user).build();
        var events = processor.process(request).events().collectList().block(Duration.ofSeconds(15));
        assertThat(events).noneMatch(AguiEvent.RunError.class::isInstance)
                .anyMatch(AguiEvent.RunFinished.class::isInstance);
    }

    private static final class ScriptedModel extends ChatModelBase {
        private final List<Set<String>> parentTools = new CopyOnWriteArrayList<>();
        private final List<Set<String>> childTools = new CopyOnWriteArrayList<>();
        private volatile String lastResult;
        private volatile String sendKey;

        @Override
        public String getModelName() {
            return "meeting-test";
        }

        @Override
        protected Flux<ChatResponse> doStream(List<Msg> messages, List<ToolSchema> tools, GenerateOptions options) {
            if (tools == null) return reply("NO_REPLY");
            Set<String> names = tools.stream().map(ToolSchema::getName).collect(Collectors.toSet());
            String text = messages.stream().filter(m -> m.getRole() == MsgRole.USER)
                    .map(Msg::getTextContent).reduce((a, b) -> b).orElse("");
            var results = messages.getLast().getContentBlocks(ToolResultBlock.class);
            if (names.contains("agent_spawn")) {
                parentTools.add(names);
                if (!results.isEmpty()) {
                    lastResult = output(results.getFirst());
                    return reply("已转达");
                }
                if (text.contains("直接调用预订工具")) {
                    return call("book_meeting_room", Map.of("roomId", "room-202", "date", "2030-12-18",
                            "startTime", "14:00", "endTime", "15:00", "attendees", 6));
                }
                if (sendKey != null) {
                    return call("agent_send", Map.of("agent_key", sendKey, "message", text));
                }
                // 故意让主助手转述时丢掉结束时间，检验委派层是否补回本轮原话。
                String task = text.equals(END) ? "用户补充了结束时间" : text;
                // 每轮故意换 label，验证续接不依赖主模型记住上一次起的名字。
                return call("agent_spawn", Map.of("agent_id", MeetingRoomAssistant.ID, "task", task,
                        "label", UUID.randomUUID().toString()));
            }
            childTools.add(names);
            if (!results.isEmpty()) {
                return reply(results.getFirst().getName().equals("query_meeting_rooms")
                        ? "201、202、302、501" : output(results.getFirst()));
            }
            if (text.contains(FIRST)) return reply("NEED_INFO 结束时间");
            if (text.contains(END)) {
                boolean known = messages.stream().anyMatch(m -> m.getTextContent().contains(FIRST));
                if (!known) return reply("NEED_INFO 缺少前文");
                String date = LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(1).toString();
                return call("query_meeting_rooms", Map.of("minAttendees", 6, "slots", List.of(
                        Map.of("date", date, "startTime", "14:00", "endTime", "15:00"))));
            }
            if (text.contains(BOOK)) {
                var query = messages.stream().flatMap(m -> m.getContentBlocks(ToolResultBlock.class).stream())
                        .filter(r -> "query_meeting_rooms".equals(r.getName())).findFirst();
                if (query.isEmpty()) return reply("NEED_INFO 缺少候选");
                var attempt = JsonMapper.builder().build().readValue(output(query.get()), MeetingRoomToolResult.class)
                        .attempts().getLast();
                var slot = attempt.slot();
                return call("book_meeting_room", Map.of("roomId", attempt.rooms().get(1).roomId(),
                        "date", slot.date().toString(), "startTime", slot.startTime().toString(),
                        "endTime", slot.endTime().toString(), "attendees", 6));
            }
            return reply("未识别的任务 " + text);
        }

        private String output(ToolResultBlock result) {
            return ((TextBlock) result.getOutput().getFirst()).getText();
        }

        private Flux<ChatResponse> call(String tool, Map<String, Object> args) {
            return response(new ToolUseBlock(UUID.randomUUID().toString(), tool, args), "tool_calls");
        }

        private Flux<ChatResponse> reply(String text) {
            return response(TextBlock.builder().text(text).build(), "stop");
        }

        private Flux<ChatResponse> response(ContentBlock block, String reason) {
            return Flux.just(ChatResponse.builder().id(UUID.randomUUID().toString()).content(List.of(block))
                    .usage(new ChatUsage(0, 0, 0.0)).finishReason(reason).build());
        }
    }
}
