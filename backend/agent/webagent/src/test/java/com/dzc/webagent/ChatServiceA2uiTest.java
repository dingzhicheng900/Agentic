package com.dzc.webagent;

import com.dzc.webagent.chat.SessionService;
import com.dzc.webagent.chat.ChatService;
import com.dzc.webagent.entity.ChatSession;
import com.dzc.webagent.entity.Message;
import com.dzc.webagent.entity.enums.MessageRole;
import com.dzc.webagent.entity.enums.MessageStatus;
import com.dzc.webagent.entity.ToolCall;
import com.dzc.webagent.entity.User;
import com.dzc.webagent.mapper.ChatSessionMapper;
import com.dzc.webagent.mapper.MessageMapper;
import com.dzc.webagent.mapper.ToolCallMapper;
import com.dzc.webagent.mapper.UserMapper;
import com.dzc.webagent.support.BaseIntegrationTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.agui.model.AguiMessage;
import io.agentscope.core.agui.model.RunAgentInput;
import io.agentscope.core.event.AgentEndEvent;
import io.agentscope.core.event.AgentStartEvent;
import io.agentscope.core.event.RequireUserConfirmEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallDeltaEvent;
import io.agentscope.core.event.ToolCallEndEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.harness.agent.HarnessAgent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.codec.ServerSentEvent;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.dzc.webagent.entity.table.MessageTableDef.MESSAGE;
import static com.dzc.webagent.entity.table.ToolCallTableDef.TOOL_CALL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A2UI 链路的 ChatService 集成（验收 3）：工具调用事件流插入 ACTIVITY_SNAPSHOT 帧；
 * 画面记录随回复落库；只有画面没有正文也落库；动作运行落用户操作消息（kind=user_action）且不进模型上下文。
 */
class ChatServiceA2uiTest extends BaseIntegrationTest {

    @Autowired ChatService chatService;
    @Autowired UserMapper userMapper;
    @Autowired ChatSessionMapper sessionMapper;
    @Autowired MessageMapper messageMapper;
    @Autowired ToolCallMapper toolCallMapper;
    // 仅用于把 SSE 帧解析成 JSON 做断言
    private final ObjectMapper om = new ObjectMapper();

    private record Fixture(String userId, String sessionId) {
    }

    private Fixture fixture(String tag) {
        User user = User.registered(tag, "x");
        userMapper.insertSelective(user);

        ChatSession session = new ChatSession();
        session.setId(UUID.randomUUID().toString());
        session.setUserId(user.getId());
        session.setTitle("新会话");
        session.setCreatedAt(SessionService.now());
        session.setUpdatedAt(SessionService.now());
        sessionMapper.insertSelective(session);
        return new Fixture(user.getId(), session.getId());
    }

    private List<JsonNode> collect(Fixture f, RunAgentInput input) throws Exception {
        List<ServerSentEvent<String>> frames = chatService.run(f.userId(), input).collectList().block();
        assertThat(frames).isNotNull();
        List<JsonNode> events = new ArrayList<>();
        for (ServerSentEvent<String> frame : frames) {
            events.add(om.readTree(frame.data()));
        }
        return events;
    }

    private List<Message> history(Fixture f) {
        return messageMapper.selectListByQuery(com.mybatisflex.core.query.QueryWrapper.create()
                .where(MESSAGE.SESSION_ID.eq(f.sessionId()))
                .orderBy(MESSAGE.CREATED_AT.asc(), MESSAGE.ID.asc()));
    }

    /** 某会话全部工具调用行（按消息与启动序） */
    private List<ToolCall> toolCallsOf(Fixture f) {
        return toolCallMapper.selectListByQuery(com.mybatisflex.core.query.QueryWrapper.create()
                .where(TOOL_CALL.MESSAGE_ID.in(history(f).stream().map(Message::getId).toList()))
                .orderBy(TOOL_CALL.SEQ.asc()));
    }

    private static List<String> types(List<JsonNode> events) {
        return events.stream().map(e -> e.get("type").asText()).toList();
    }

    /** 带工具调用的一轮：TOOL_CALL_END 之后插一帧 ACTIVITY_SNAPSHOT，画面随回复落库 */
    @Test
    void toolCallRunInsertsSnapshotAndPersistsSurface() throws Exception {
        Fixture f = fixture("a2ui_chat1");
        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.just(
                new AgentStartEvent(f.sessionId(), "r1", "web-agent"),
                new ToolCallStartEvent("r1", "call_1", "ask_user"),
                new ToolCallDeltaEvent("r1", "call_1", "ask_user", "{\"question\":"),
                new ToolCallDeltaEvent("r1", "call_1", "ask_user", "\"这周学什么？\",\"options\":[\"甲\",\"乙\"]}"),
                new ToolCallEndEvent("r1", "call_1", "ask_user"),
                new TextBlockDeltaEvent("r1", "b1", "选好点一下就行。"),
                new AgentEndEvent("r1")));

        RunAgentInput input = RunAgentInput.builder()
                .threadId(f.sessionId())
                .runId("run-1")
                .messages(List.of(AguiMessage.userMessage("m1", "这周学什么？")))
                .build();
        List<JsonNode> events = collect(f, input);

        // 快照帧在 TOOL_CALL_END 之后、TEXT_MESSAGE 之前，字段符合设计第 8 节
        assertThat(types(events)).containsSubsequence(
                "RUN_STARTED", "TOOL_CALL_START", "TOOL_CALL_ARGS", "TOOL_CALL_END",
                "ACTIVITY_SNAPSHOT", "TEXT_MESSAGE_START", "RUN_FINISHED");
        int snapshotIndex = types(events).indexOf("ACTIVITY_SNAPSHOT");
        JsonNode snapshot = events.get(snapshotIndex);
        assertThat(snapshot.get("messageId").asText()).isEqualTo("a2ui-surface-call_1");
        assertThat(snapshot.get("activityType").asText()).isEqualTo("a2ui-surface");
        assertThat(snapshot.get("replace").asBoolean()).isTrue();
        assertThat(snapshot.get("content").get("toolCallId").asText()).isEqualTo("call_1");
        assertThat(snapshot.get("content").get("toolName").asText()).isEqualTo("ask_user");
        JsonNode operation = snapshot.get("content").get("a2ui_operations").get(0);
        assertThat(operation.get("version").asText()).isEqualTo("1.0");
        assertThat(operation.get("createSurface").get("surfaceId").asText()).startsWith("a2ui-");
        assertThat(operation.get("createSurface").get("components").isArray()).isTrue();

        // 落库：assistant 行带画面记录 JSON（按发出顺序）
        List<Message> history = messageMapper.selectListByQuery(com.mybatisflex.core.query.QueryWrapper.create()
                .where(MESSAGE.SESSION_ID.eq(f.sessionId()))
                .orderBy(MESSAGE.CREATED_AT.asc(), MESSAGE.ID.asc()));
        assertThat(history).extracting(Message::getRole).containsExactly(MessageRole.USER, MessageRole.ASSISTANT);
        JsonNode a2ui = om.readTree(history.get(1).getA2ui());
        assertThat(a2ui.isArray()).isTrue();
        assertThat(a2ui.get(0).get("toolCallId").asText()).isEqualTo("call_1");
        assertThat(a2ui.get(0).get("toolName").asText()).isEqualTo("ask_user");
        assertThat(a2ui.get(0).get("surfaceId").asText())
                .isEqualTo(operation.get("createSurface").get("surfaceId").asText());
        assertThat(a2ui.get(0).get("operations").isArray()).isTrue();

        // 同一轮的 ask_user 调用也落 tool_calls 行：画面记录与过程记录并存
        List<ToolCall> calls = toolCallsOf(f);
        assertThat(calls).hasSize(1);
        assertThat(calls.get(0).getToolCallId()).isEqualTo("call_1");
        assertThat(calls.get(0).getToolName()).isEqualTo("ask_user");
        assertThat(calls.get(0).getArguments()).contains("这周学什么");
        assertThat(calls.get(0).getMessageId()).isEqualTo(history.get(1).getId());
    }

    /** 自绘画面要比较实际 SSE 帧与落库 JSON，直接检查序列化前的快照看不出两套编码器的差异。 */
    @Test
    void renderA2uiStreamsSameOperationsAsHistory() throws Exception {
        Fixture f = fixture("a2ui_quiz");
        String args = """
                {"components":[{"id":"root","component":"ChoicePicker","label":"请选择",
                  "options":[{"label":"甲","value":"A"},{"label":"乙","value":"B"}],
                  "value":{"@path":"/quiz/selected"}}],
                 "dataModel":{"quiz":{"selected":[]}}}
                """;
        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.just(
                new AgentStartEvent(f.sessionId(), "r1", "web-agent"),
                new ToolCallStartEvent("r1", "call_quiz", "render_a2ui"),
                new ToolCallDeltaEvent("r1", "call_quiz", "render_a2ui", args),
                new ToolCallEndEvent("r1", "call_quiz", "render_a2ui"),
                new AgentEndEvent("r1")));

        List<JsonNode> events = collect(f, RunAgentInput.builder()
                .threadId(f.sessionId())
                .runId("run-quiz")
                .messages(List.of(AguiMessage.userMessage("m1", "出一道完形填空选择题")))
                .build());

        assertThat(types(events)).containsOnlyOnce("ACTIVITY_SNAPSHOT");
        JsonNode live = events.get(types(events).indexOf("ACTIVITY_SNAPSHOT")).at("/content/a2ui_operations");
        JsonNode surface = live.at("/0/createSurface");
        JsonNode expected = om.readTree(args);
        assertThat(surface.get("components")).isEqualTo(expected.get("components"));
        assertThat(surface.get("dataModel")).isEqualTo(expected.get("dataModel"));
        JsonNode saved = om.readTree(history(f).getLast().getA2ui());
        assertThat(live).isEqualTo(saved.at("/0/operations"));
    }

    /** 只有画面没有正文：也落库，content 存空串 */
    @Test
    void surfaceOnlyRunPersistsEmptyContent() throws Exception {
        Fixture f = fixture("a2ui_chat2");
        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.just(
                new AgentStartEvent(f.sessionId(), "r1", "web-agent"),
                new ToolCallStartEvent("r1", "call_2", "ask_user"),
                new ToolCallDeltaEvent("r1", "call_2", "ask_user", "{\"question\":\"继续吗？\"}"),
                new ToolCallEndEvent("r1", "call_2", "ask_user"),
                new AgentEndEvent("r1")));

        RunAgentInput input = RunAgentInput.builder()
                .threadId(f.sessionId())
                .runId("run-1")
                .messages(List.of(AguiMessage.userMessage("m1", "继续吗？")))
                .build();
        List<JsonNode> events = collect(f, input);

        assertThat(types(events)).contains("ACTIVITY_SNAPSHOT").contains("RUN_FINISHED");
        List<Message> history = messageMapper.selectListByQuery(com.mybatisflex.core.query.QueryWrapper.create()
                .where(MESSAGE.SESSION_ID.eq(f.sessionId()))
                .orderBy(MESSAGE.CREATED_AT.asc(), MESSAGE.ID.asc()));
        assertThat(history).extracting(Message::getRole).containsExactly(MessageRole.USER, MessageRole.ASSISTANT);
        assertThat(history.get(1).getContent()).isEmpty();
        assertThat(history.get(1).getA2ui()).contains("call_2");
    }

    /** 动作文本的 forwardedProps 构造：顶层旧键 a2uiAction，或新传输 runConfig.a2uiAction（与 buildRunInput 一致） */
    private static Map<String, Object> actionProps(String key, String name, String answer) {
        Map<String, Object> userAction = Map.of(
                "name", name,
                "surfaceId", "a2ui-x",
                "sourceComponentId", "option-1",
                "timestamp", "2026-12-10T12:00:00.000Z",
                "context", Map.of("answer", answer));
        Map<String, Object> action = Map.of("userAction", userAction);
        return "runConfig".equals(key)
                ? Map.of("runConfig", (Object) Map.of("a2uiAction", (Object) action))
                : Map.of(key, action);
    }

    /** 断言 agent 只收到一条注入消息（用户操作消息不进模型上下文），并返回该文本 */
    private String capturedAgentInputText() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Msg>> msgs = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<RuntimeContext> ctx = ArgumentCaptor.forClass(RuntimeContext.class);
        verify(harnessAgent).streamEvents(msgs.capture(), ctx.capture());
        assertThat(msgs.getValue()).hasSize(1);
        assertThat(msgs.getValue().getFirst().getTextContent()).contains("[A2UI 界面动作]");
        return msgs.getValue().getFirst().getTextContent();
    }

    /** 某会话全部消息行（按落库序） */
    private List<Message> rows(Fixture f) {
        return messageMapper.selectListByQuery(com.mybatisflex.core.query.QueryWrapper.create()
                .where(MESSAGE.SESSION_ID.eq(f.sessionId()))
                .orderBy(MESSAGE.CREATED_AT.asc(), MESSAGE.ID.asc()));
    }

    /**
     * 动作运行（新传输）：thread.append 带来的用户操作消息与 runConfig 键下的动作一起到达。
     * 用户操作消息落库（kind=user_action，a2ui 列存动作 JSON），agent 收到注入文本且不含展示消息正文。
     */
    @Test
    void actionRunWithCarriedMessagePersistsUserAction() throws Exception {
        Fixture f = fixture("a2ui_chat3");
        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.just(
                new AgentStartEvent(f.sessionId(), "r1", "web-agent"),
                new TextBlockDeltaEvent("r1", "b1", "收到你的选择。"),
                new AgentEndEvent("r1")));

        String carried = "已通过界面卡片提交（ask_user_submit）：answer=前端";
        RunAgentInput input = RunAgentInput.builder()
                .threadId(f.sessionId())
                .runId("run-2")
                .messages(List.of(AguiMessage.userMessage("m1", carried)))
                .forwardedProps(actionProps("runConfig", "ask_user_submit", "前端"))
                .build();
        List<JsonNode> events = collect(f, input);

        assertThat(types(events)).contains("RUN_FINISHED");

        // agent 只收到注入的动作文本，客户端带来的展示消息正文不进模型上下文
        String agentInput = capturedAgentInputText();
        assertThat(agentInput).contains("ask_user_submit").contains("前端").doesNotContain(carried);

        // 用户操作消息行 + 本轮 assistant 行；动作 JSON 原样进 a2ui 列
        List<Message> rows = rows(f);
        assertThat(rows).extracting(Message::getRole).containsExactly(MessageRole.USER, MessageRole.ASSISTANT);
        assertThat(rows.getFirst().getKind()).isEqualTo(Message.KIND_USER_ACTION);
        assertThat(rows.getFirst().getContent()).isEqualTo(carried);
        JsonNode actionJson = om.readTree(rows.getFirst().getA2ui());
        assertThat(actionJson.get("name").asText()).isEqualTo("ask_user_submit");
        assertThat(actionJson.get("surfaceId").asText()).isEqualTo("a2ui-x");
        assertThat(actionJson.get("context").get("answer").asText()).isEqualTo("前端");
        assertThat(rows.getLast().getContent()).isEqualTo("收到你的选择。");
    }

    /** 动作运行（旧传输，顶层键、无伴随消息）：同样落用户操作消息行，content 用服务端摘要兜底 */
    @Test
    void legacyActionRunPersistsUserActionWithServerSummary() throws Exception {
        Fixture f = fixture("a2ui_chat7");
        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.just(
                new AgentStartEvent(f.sessionId(), "r1", "web-agent"),
                new TextBlockDeltaEvent("r1", "b1", "收到你的选择。"),
                new AgentEndEvent("r1")));

        RunAgentInput input = RunAgentInput.builder()
                .threadId(f.sessionId())
                .runId("run-2b")
                .messages(List.of())
                .forwardedProps(actionProps("a2uiAction", "ask_user_submit", "前端"))
                .build();
        List<JsonNode> events = collect(f, input);

        assertThat(types(events)).contains("RUN_FINISHED");
        assertThat(capturedAgentInputText()).contains("ask_user_submit");

        List<Message> rows = rows(f);
        assertThat(rows).extracting(Message::getRole).containsExactly(MessageRole.USER, MessageRole.ASSISTANT);
        assertThat(rows.getFirst().getKind()).isEqualTo(Message.KIND_USER_ACTION);
        assertThat(rows.getFirst().getContent())
                .isEqualTo("已通过界面卡片提交（ask_user_submit）：answer=前端");
        assertThat(rows.getFirst().getA2ui()).contains("\"surfaceId\":\"a2ui-x\"");
    }

    /** 动作超长按 400 拒绝（不可信文本的体积上限），顶层旧键与 runConfig 新键都拦 */
    @Test
    void oversizedActionIsRejected() {
        Fixture f = fixture("a2ui_chat4");
        char[] big = new char[17 * 1024];
        java.util.Arrays.fill(big, 'x');
        Map<String, Object> bigAction = Map.of("userAction", Map.of("answer", new String(big)));

        Map<String, Object> topLevel = Map.of("a2uiAction", (Object) bigAction);
        Map<String, Object> nested = Map.of("runConfig", (Object) Map.of("a2uiAction", (Object) bigAction));
        for (Map<String, Object> props : List.of(topLevel, nested)) {
            RunAgentInput input = RunAgentInput.builder()
                    .threadId(f.sessionId())
                    .runId("run-3")
                    .messages(List.of())
                    .forwardedProps(props)
                    .build();

            com.dzc.webagent.exception.BizException ex =
                    org.assertj.core.api.Assertions.catchThrowableOfType(
                            () -> chatService.run(f.userId(), input),
                            com.dzc.webagent.exception.BizException.class);
            assertThat(ex.getCode()).isEqualTo(com.dzc.webagent.exception.ErrorCode.ACTION_TOO_LARGE);
        }
    }

    /** ask_user 等待回答的 interrupt outcome：状态 completed（等待类不算被停止），半截工具照落供回放「等待确认」 */
    @Test
    void askUserInterruptOutcomeIsCompletedNotStopped() throws Exception {
        Fixture f = fixture("a2ui_chat5");
        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.just(
                new ToolCallStartEvent("r1", "call_1", "ask_user"),
                new RequireUserConfirmEvent("r1", List.of(new ToolUseBlock("call_1", "ask_user", Map.of()))),
                new AgentEndEvent("r1")));

        RunAgentInput input = RunAgentInput.builder()
                .threadId(f.sessionId())
                .runId("run-1")
                .messages(List.of(AguiMessage.userMessage("m1", "继续吗？")))
                .build();
        List<JsonNode> events = collect(f, input);

        // 没有参数增量就没有画面快照（无 args 不插帧），本例只关心结束状态
        JsonNode runFinished = events.get(events.size() - 1);
        assertThat(runFinished.get("type").asText()).isEqualTo("RUN_FINISHED");
        assertThat(runFinished.get("outcome").get("type").asText()).isEqualTo("interrupt");

        List<Message> history = history(f);
        assertThat(history).extracting(Message::getRole).containsExactly(MessageRole.USER, MessageRole.ASSISTANT);
        assertThat(history.get(1).getStatus()).isEqualTo(MessageStatus.COMPLETED);
        // 半截 ask_user 调用照落（无 result），回放按「等待确认」呈现，与实时一致
        List<ToolCall> calls = toolCallsOf(f);
        assertThat(calls).hasSize(1);
        assertThat(calls.get(0).getToolName()).isEqualTo("ask_user");
        assertThat(calls.get(0).getResult()).isNull();
    }

    /** interrupt 落在其他工具上（如权限确认被拒后停止）：状态 stopped */
    @Test
    void interruptOnOtherToolMeansStopped() throws Exception {
        Fixture f = fixture("a2ui_chat6");
        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.just(
                new ToolCallStartEvent("r1", "call_2", "bash"),
                new RequireUserConfirmEvent("r1", List.of(new ToolUseBlock("call_2", "bash", Map.of()))),
                new AgentEndEvent("r1")));

        RunAgentInput input = RunAgentInput.builder()
                .threadId(f.sessionId())
                .runId("run-1")
                .messages(List.of(AguiMessage.userMessage("m1", "跑个命令")))
                .build();
        collect(f, input);

        List<Message> history = history(f);
        assertThat(history).extracting(Message::getRole).containsExactly(MessageRole.USER, MessageRole.ASSISTANT);
        assertThat(history.get(1).getStatus()).isEqualTo(MessageStatus.STOPPED);
    }
}
