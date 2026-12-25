package com.dzc.webagent;

import com.dzc.webagent.chat.ChatService;
import com.dzc.webagent.chat.SessionService;
import com.dzc.webagent.entity.ChatSession;
import com.dzc.webagent.entity.Message;
import com.dzc.webagent.entity.enums.MessageRole;
import com.dzc.webagent.entity.enums.MessageStatus;
import com.dzc.webagent.entity.MessageBlock;
import com.dzc.webagent.entity.ToolCall;
import com.dzc.webagent.entity.User;
import com.dzc.webagent.exception.BizException;
import com.dzc.webagent.exception.ErrorCode;
import com.dzc.webagent.mapper.ChatSessionMapper;
import com.dzc.webagent.mapper.MessageBlockMapper;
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
import io.agentscope.core.event.ThinkingBlockDeltaEvent;
import io.agentscope.core.event.ThinkingBlockEndEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallDeltaEvent;
import io.agentscope.core.event.ToolCallEndEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.event.ToolResultEndEvent;
import io.agentscope.core.event.ToolResultStartEvent;
import io.agentscope.core.event.ToolResultTextDeltaEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.ToolResultState;
import io.agentscope.harness.agent.HarnessAgent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.codec.ServerSentEvent;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static com.dzc.webagent.entity.table.MessageBlockTableDef.MESSAGE_BLOCK;
import static com.dzc.webagent.entity.table.MessageTableDef.MESSAGE;
import static com.dzc.webagent.entity.table.ToolCallTableDef.TOOL_CALL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** ChatService：RunAgentInput → AG-UI 事件流（SSE 帧）+ 落库时序 + 同会话并发闸门（HarnessAgent 用 Mockito 模拟）。 */
class ChatServiceTest extends BaseIntegrationTest {

    @Autowired ChatService chatService;
    @Autowired UserMapper userMapper;
    @Autowired ChatSessionMapper sessionMapper;
    @Autowired MessageMapper messageMapper;
    @Autowired ToolCallMapper toolCallMapper;
    @Autowired MessageBlockMapper messageBlockMapper;
    // 仅用于把 SSE 帧解析成 JSON 做断言（AG-UI 模型是 Jackson 2 注解）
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

    /** AG-UI RunAgentInput：会话 id 作 threadId，messages 为入参给出的对话 */
    private static RunAgentInput input(String sessionId, AguiMessage... messages) {
        return RunAgentInput.builder()
                .threadId(sessionId)
                .runId("run-1")
                .messages(List.of(messages))
                .build();
    }

    /** 收下整条流，把每帧 data 解析成 AG-UI 事件 JSON */
    private List<JsonNode> collect(Fixture f, RunAgentInput input) throws Exception {
        List<ServerSentEvent<String>> frames = chatService.run(f.userId(), input).collectList().block();
        assertThat(frames).isNotNull();
        List<JsonNode> events = new ArrayList<>();
        for (ServerSentEvent<String> frame : frames) {
            events.add(om.readTree(frame.data()));
        }
        return events;
    }

    private static List<String> types(List<JsonNode> events) {
        return events.stream().map(e -> e.get("type").asText()).toList();
    }

    @Test
    void streamsAguiEventsAndPersistsBothMessages() throws Exception {
        Fixture f = fixture("chat_s1");
        // 客户端带了全量历史：服务端记忆，只应把最后一轮之后的 user 消息喂给 agent
        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.just(
                new AgentStartEvent(f.sessionId(), "r1", "web-agent"),
                new ThinkingBlockDeltaEvent("r1", "t1", "想一想"),
                new TextBlockDeltaEvent("r1", "b1", "你"),
                new TextBlockDeltaEvent("r1", "b1", "好！"),
                new AgentEndEvent("r1")));

        List<JsonNode> events = collect(f, input(f.sessionId(),
                AguiMessage.userMessage("m1", "上一轮"),
                AguiMessage.assistantMessage("m2", "上一答"),
                AguiMessage.userMessage("m3", "打招呼")));

        assertThat(types(events)).containsExactly(
                "RUN_STARTED",
                "REASONING_MESSAGE_START", "REASONING_MESSAGE_CONTENT",
                "TEXT_MESSAGE_START", "TEXT_MESSAGE_CONTENT", "TEXT_MESSAGE_CONTENT",
                "TEXT_MESSAGE_END", "REASONING_MESSAGE_END",
                "RUN_FINISHED");
        assertThat(events).allSatisfy(e -> {
            assertThat(e.get("threadId").asText()).isEqualTo(f.sessionId());
            assertThat(e.get("runId").asText()).isEqualTo("run-1");
        });
        assertThat(events.get(4).get("delta").asText()).isEqualTo("你");
        assertThat(events.get(5).get("delta").asText()).isEqualTo("好！");

        // 喂给 agent 的只有本轮新消息；会话归属靠 (userId, sessionId=threadId) 定位
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Msg>> msgs = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<RuntimeContext> ctx = ArgumentCaptor.forClass(RuntimeContext.class);
        verify(harnessAgent).streamEvents(msgs.capture(), ctx.capture());
        assertThat(msgs.getValue()).extracting(Msg::getTextContent).containsExactly("打招呼");
        assertThat(ctx.getValue().getUserId()).isEqualTo(f.userId());
        assertThat(ctx.getValue().getSessionId()).isEqualTo(f.sessionId());

        // 落库：user + assistant 两条（毫秒时间戳保证顺序），标题取首条用户消息
        List<Message> history = history(f);
        assertThat(history).extracting(Message::getRole).containsExactly(MessageRole.USER, MessageRole.ASSISTANT);
        assertThat(history.get(1).getContent()).isEqualTo("你好！");
        assertThat(history.get(1).getThinking()).isEqualTo("想一想");
        // 正常结束轮次的状态与思考起止时间（供回放显示思考耗时）
        assertThat(history.get(0).getStatus()).isNull();
        assertThat(history.get(1).getStatus()).isEqualTo(MessageStatus.COMPLETED);
        assertThat(history.get(1).getThinkingStartedAt()).isNotNull();
        assertThat(history.get(1).getThinkingEndedAt()).isNotNull();
        assertThat(history.get(1).getThinkingEndedAt()).isGreaterThanOrEqualTo(history.get(1).getThinkingStartedAt());

        // 块序列按出现顺序：思考在前、正文在后，思考块带自己的起止时间
        List<MessageBlock> blocks = blocksOf(f);
        assertThat(blocks).extracting(MessageBlock::getKind).containsExactly("reasoning", "text");
        assertThat(blocks).extracting(MessageBlock::getText).containsExactly("想一想", "你好！");
        assertThat(blocks).allSatisfy(block -> {
            assertThat(block.getMessageId()).isEqualTo(history.get(1).getId());
            assertThat(block.getToolCallId()).isNull();
        });
        assertThat(blocks.get(0).getStartedAt()).isNotNull();
        assertThat(blocks.get(0).getEndedAt()).isNotNull();
        assertThat(blocks.get(1).getStartedAt()).isNull();
        assertThat(blocks.get(1).getEndedAt()).isNull();

        ChatSession session = sessionMapper.selectOneById(f.sessionId());
        assertThat(session.getTitle()).isEqualTo("打招呼");
    }

    /**
     * 多步轮次的块序列：思考、一句话、工具、再思考、再一句话按事件到达顺序逐块记录——
     * 平铺的 content / thinking 还原不出谁先谁后，回放拆消息、排过程区全靠它。
     */
    @Test
    void multiStepRunPersistsBlocksInArrivalOrder() throws Exception {
        Fixture f = fixture("chat_b1");
        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.just(
                new ThinkingBlockDeltaEvent("r1", "t1", "先想"),
                new ThinkingBlockEndEvent("r1", "t1"),
                new TextBlockDeltaEvent("r1", "b1", "先看看"),
                new ToolCallStartEvent("r1", "call_1", "read_file"),
                new ToolCallDeltaEvent("r1", "call_1", "read_file", "{\"path\":\"a.md\"}"),
                new ToolCallEndEvent("r1", "call_1", "read_file"),
                new ToolResultStartEvent("r1", "call_1", "read_file"),
                new ToolResultTextDeltaEvent("r1", "call_1", "read_file", "文件内容"),
                new ToolResultEndEvent("r1", "call_1", "read_file", ToolResultState.SUCCESS),
                new ThinkingBlockDeltaEvent("r2", "t1", "再想"),
                new ThinkingBlockEndEvent("r2", "t1"),
                new TextBlockDeltaEvent("r2", "b1", "看完了"),
                new AgentEndEvent("r2")));

        collect(f, input(f.sessionId(), AguiMessage.userMessage("m1", "读一下 a.md")));

        List<Message> history = history(f);
        Message assistant = history.get(1);
        // 平铺列照旧是全文
        assertThat(assistant.getContent()).isEqualTo("先看看看完了");
        assertThat(assistant.getThinking()).isEqualTo("先想再想");

        List<MessageBlock> blocks = blocksOf(f);
        assertThat(blocks).extracting(MessageBlock::getKind)
                .containsExactly("reasoning", "text", "tool", "reasoning", "text");
        assertThat(blocks).extracting(MessageBlock::getText)
                .containsExactly("先想", "先看看", null, "再想", "看完了");
        assertThat(blocks).extracting(MessageBlock::getToolCallId)
                .containsExactly(null, null, "call_1", null, null);
        // seq 是统一编号的出现顺序
        assertThat(blocks).extracting(MessageBlock::getSeq).containsExactly(0, 1, 2, 3, 4);
        // 每个思考块各有起止时间（跨步骤的思考不再共用第一个的）
        assertThat(blocks.get(3).getStartedAt()).isGreaterThanOrEqualTo(blocks.get(0).getEndedAt());
        assertThat(blocks.get(3).getEndedAt()).isNotNull();
    }

    /** 全是空白的正文块也落：它不渲染，但实时视图照样在它那里另起一条助手消息 */
    @Test
    void blankTextBlockIsPersistedAsMessageBoundary() throws Exception {
        Fixture f = fixture("chat_b2");
        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.just(
                new ThinkingBlockDeltaEvent("r1", "t1", "想"),
                new TextBlockDeltaEvent("r1", "b1", " \n\n "),
                new AgentEndEvent("r1")));

        collect(f, input(f.sessionId(), AguiMessage.userMessage("m1", "问个问题")));

        List<MessageBlock> blocks = blocksOf(f);
        assertThat(blocks).extracting(MessageBlock::getKind).containsExactly("reasoning", "text");
        assertThat(blocks.get(1).getText()).isEqualTo(" \n\n ");
    }

    @Test
    void streamFailureBecomesRunErrorAndPartialTextIsPersisted() throws Exception {
        Fixture f = fixture("chat_s5");
        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.concat(
                Flux.just(new TextBlockDeltaEvent("r1", "b1", "半截")),
                Flux.error(new RuntimeException("模型调用失败"))));

        List<JsonNode> events = collect(f, input(f.sessionId(), AguiMessage.userMessage("m1", "问个问题")));

        // RUN_ERROR 与 RUN_FINISHED 互斥：出错时以 RUN_ERROR 收尾
        assertThat(types(events)).containsExactly(
                "TEXT_MESSAGE_START", "TEXT_MESSAGE_CONTENT", "TEXT_MESSAGE_END", "RUN_ERROR");
        assertThat(events.get(3).get("message").asText()).isEqualTo("模型调用失败");
        assertThat(events.get(3).get("code").asText()).isEqualTo("INTERNAL_ERROR");

        List<Message> history = history(f);
        assertThat(history).extracting(Message::getRole).containsExactly(MessageRole.USER, MessageRole.ASSISTANT);
        assertThat(history.get(1).getContent()).isEqualTo("半截");
        // RUN_ERROR 收尾：状态标 error，半截正文照常落库
        assertThat(history.get(1).getStatus()).isEqualTo(MessageStatus.ERROR);
    }

    @Test
    void emptyRunInputIsRejected() {
        Fixture f = fixture("chat_s6");

        // 没有消息也没有 resume
        BizException noMessages = catchThrowableOfType(
                () -> chatService.run(f.userId(), input(f.sessionId())), BizException.class);
        assertThat(noMessages.getCode()).isEqualTo(ErrorCode.EMPTY_MESSAGE);
        assertThat(noMessages.getMessage()).isEqualTo("消息内容不能为空");

        // 纯空白文本同样算空
        BizException blank = catchThrowableOfType(
                () -> chatService.run(f.userId(), input(f.sessionId(), AguiMessage.userMessage("m1", "  "))),
                BizException.class);
        assertThat(blank.getMessage()).isEqualTo("消息内容不能为空");
    }

    @Test
    void secondStreamOnSameSessionIs409() {
        Fixture f = fixture("chat_s2");
        // Flux.never()：第一条流不结束，闸门一直占着（未被订阅也计入，闸门在方法入口同步抢占）
        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.never());

        chatService.run(f.userId(), input(f.sessionId(), AguiMessage.userMessage("m1", "第一条")));

        BizException ex = catchThrowableOfType(
                () -> chatService.run(f.userId(), input(f.sessionId(), AguiMessage.userMessage("m2", "第二条"))),
                BizException.class);
        assertThat(ex.getCode()).isEqualTo(ErrorCode.SESSION_BUSY);
    }

    @Test
    void clientDisconnectInterruptsAgentAndReleasesGate() throws Exception {
        Fixture f = fixture("chat_s7");
        // 先吐半截文本，然后一直不结束：模拟还在生成时用户点了停止 / 刷新了页面
        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.concat(
                Flux.just(new TextBlockDeltaEvent("r1", "b1", "半截")),
                Flux.never()));

        Flux<ServerSentEvent<String>> stream = chatService.run(f.userId(),
                input(f.sessionId, AguiMessage.userMessage("m1", "问个问题")));
        CountDownLatch firstFrame = new CountDownLatch(1);
        Disposable subscription = stream.doOnNext(frame -> firstFrame.countDown()).subscribe();
        assertThat(firstFrame.await(5, TimeUnit.SECONDS)).isTrue();

        // 取消订阅 = 客户端断开 SSE
        subscription.dispose();

        // 断连即协作式中断，agent 不会在后台空跑
        verify(harnessAgent).interrupt(f.userId(), f.sessionId());
        // 闸门已释放：同会话的下一条流不再 409
        chatService.run(f.userId(), input(f.sessionId, AguiMessage.userMessage("m2", "接着问")));
        // 半截回复照常落库，状态标 stopped
        List<Message> history = history(f);
        assertThat(history).extracting(Message::getRole).containsExactly(MessageRole.USER, MessageRole.ASSISTANT, MessageRole.USER);
        assertThat(history.get(1).getContent()).isEqualTo("半截");
        assertThat(history.get(1).getStatus()).isEqualTo(MessageStatus.STOPPED);
    }

    @Test
    void otherUsersSessionIsRejected() {
        Fixture f = fixture("chat_s3");
        Fixture other = fixture("chat_s4");

        BizException ex = catchThrowableOfType(
                () -> chatService.run(other.userId(), input(f.sessionId(), AguiMessage.userMessage("m1", "偷看"))),
                BizException.class);
        assertThat(ex.getCode()).isEqualTo(ErrorCode.SESSION_NOT_FOUND);
    }

    /**
     * 优雅停机：ContextClosedEvent 回调（早于容器的优雅等待窗口）中断全部在跑的会话，
     * agent 协作式收尾 → RUN_FINISHED → SSE 自然结束，不必等满超时，半截回复照常落库为 stopped。
     */
    @Test
    void contextClosedInterruptsActiveSessions() throws Exception {
        Fixture f = fixture("chat_s8");
        // 半截文本后一直不结束：模拟关闭时正在生成
        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.concat(
                Flux.just(new TextBlockDeltaEvent("r1", "b1", "生成中")),
                Flux.never()));

        Flux<ServerSentEvent<String>> stream = chatService.run(f.userId(),
                input(f.sessionId, AguiMessage.userMessage("m1", "问个问题")));
        CountDownLatch firstFrame = new CountDownLatch(1);
        Disposable subscription = stream.doOnNext(frame -> firstFrame.countDown()).subscribe();
        assertThat(firstFrame.await(5, TimeUnit.SECONDS)).isTrue();

        chatService.onContextClosed();
        verify(harnessAgent).interrupt(f.userId(), f.sessionId());

        subscription.dispose();
    }

    /** 工具调用轮：TOOL_CALL_* 全链路落库——参数拼接、结果挂上、启动序、起止时间 */
    @Test
    void toolCallRunPersistsToolCallRows() throws Exception {
        Fixture f = fixture("chat_t1");
        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.just(
                new ToolCallStartEvent("r1", "call_1", "read_file"),
                new ToolCallDeltaEvent("r1", "call_1", "read_file", "{\"path\":"),
                new ToolCallDeltaEvent("r1", "call_1", "read_file", "\"a.md\"}"),
                new ToolCallEndEvent("r1", "call_1", "read_file"),
                new ToolResultStartEvent("r1", "call_1", "read_file"),
                new ToolResultTextDeltaEvent("r1", "call_1", "read_file", "文件内容"),
                new ToolResultEndEvent("r1", "call_1", "read_file", ToolResultState.SUCCESS),
                new TextBlockDeltaEvent("r1", "b1", "读完给你总结。"),
                new AgentEndEvent("r1")));

        collect(f, input(f.sessionId(), AguiMessage.userMessage("m1", "读一下 a.md")));

        List<Message> history = history(f);
        assertThat(history).extracting(Message::getRole).containsExactly(MessageRole.USER, MessageRole.ASSISTANT);
        Message assistant = history.get(1);
        assertThat(assistant.getStatus()).isEqualTo(MessageStatus.COMPLETED);

        List<ToolCall> calls = toolCallsOf(f);
        assertThat(calls).hasSize(1);
        ToolCall call = calls.get(0);
        assertThat(call.getMessageId()).isEqualTo(assistant.getId());
        assertThat(call.getToolCallId()).isEqualTo("call_1");
        assertThat(call.getToolName()).isEqualTo("read_file");
        assertThat(call.getArguments()).isEqualTo("{\"path\":\"a.md\"}");
        assertThat(call.getResult()).isEqualTo("文件内容");
        assertThat(call.getSeq()).isZero();
        assertThat(call.getStartedAt()).isNotNull();
        assertThat(call.getEndedAt()).isNotNull();
        assertThat(call.getEndedAt()).isGreaterThanOrEqualTo(call.getStartedAt());
    }

    /** 断连即中断：状态 stopped，半截工具（Start+Args 无 End/Result）照落——参数半截、起止缺失 */
    @Test
    void clientDisconnectMarksStoppedAndPersistsHalfToolCall() throws Exception {
        Fixture f = fixture("chat_t2");
        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.concat(
                Flux.just(
                        new ToolCallStartEvent("r1", "call_1", "bash"),
                        new ToolCallDeltaEvent("r1", "call_1", "bash", "{\"command\":"),
                        new TextBlockDeltaEvent("r1", "b1", "先说说")),
                Flux.never()));
        // 半截参数：Start+Args 已过、End/Result 未到

        Flux<ServerSentEvent<String>> stream = chatService.run(f.userId(),
                input(f.sessionId, AguiMessage.userMessage("m1", "跑个命令")));
        CountDownLatch firstFrame = new CountDownLatch(1);
        Disposable subscription = stream.doOnNext(frame -> firstFrame.countDown()).subscribe();
        assertThat(firstFrame.await(5, TimeUnit.SECONDS)).isTrue();
        subscription.dispose();

        List<Message> history = history(f);
        assertThat(history).extracting(Message::getRole).containsExactly(MessageRole.USER, MessageRole.ASSISTANT);
        assertThat(history.get(1).getStatus()).isEqualTo(MessageStatus.STOPPED);

        List<ToolCall> calls = toolCallsOf(f);
        assertThat(calls).hasSize(1);
        ToolCall call = calls.get(0);
        assertThat(call.getToolCallId()).isEqualTo("call_1");
        assertThat(call.getToolName()).isEqualTo("bash");
        assertThat(call.getArguments()).isEqualTo("{\"command\":");
        assertThat(call.getResult()).isNull();
        assertThat(call.getStartedAt()).isNotNull();
        assertThat(call.getEndedAt()).isNull();
    }

    /** 仅思考被中断：正文没有、思考照落，content 存空串、状态 stopped（修复整轮丢失） */
    @Test
    void thinkingOnlyInterruptedRunPersistsThinkingWithStoppedStatus() throws Exception {
        Fixture f = fixture("chat_t3");
        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.concat(
                Flux.just(new ThinkingBlockDeltaEvent("r1", "t1", "想一想")),
                Flux.never()));

        Flux<ServerSentEvent<String>> stream = chatService.run(f.userId(),
                input(f.sessionId, AguiMessage.userMessage("m1", "问个难的")));
        CountDownLatch firstFrame = new CountDownLatch(1);
        Disposable subscription = stream.doOnNext(frame -> firstFrame.countDown()).subscribe();
        assertThat(firstFrame.await(5, TimeUnit.SECONDS)).isTrue();
        subscription.dispose();

        List<Message> history = history(f);
        assertThat(history).extracting(Message::getRole).containsExactly(MessageRole.USER, MessageRole.ASSISTANT);
        Message assistant = history.get(1);
        assertThat(assistant.getStatus()).isEqualTo(MessageStatus.STOPPED);
        assertThat(assistant.getContent()).isEmpty();
        assertThat(assistant.getThinking()).isEqualTo("想一想");
        assertThat(assistant.getThinkingStartedAt()).isNotNull();
        // 思考中被中断：没有结束时刻
        assertThat(assistant.getThinkingEndedAt()).isNull();
        // 块序列只有这一个没想完的思考块
        List<MessageBlock> blocks = blocksOf(f);
        assertThat(blocks).extracting(MessageBlock::getKind).containsExactly("reasoning");
        assertThat(blocks.get(0).getText()).isEqualTo("想一想");
        assertThat(blocks.get(0).getStartedAt()).isNotNull();
        assertThat(blocks.get(0).getEndedAt()).isNull();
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

    /** 某会话全部消息块行（按消息与出现顺序） */
    private List<MessageBlock> blocksOf(Fixture f) {
        return messageBlockMapper.selectListByQuery(com.mybatisflex.core.query.QueryWrapper.create()
                .where(MESSAGE_BLOCK.MESSAGE_ID.in(history(f).stream().map(Message::getId).toList()))
                .orderBy(MESSAGE_BLOCK.SEQ.asc()));
    }
}
