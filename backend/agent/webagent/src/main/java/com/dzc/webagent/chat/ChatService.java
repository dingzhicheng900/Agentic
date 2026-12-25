package com.dzc.webagent.chat;

import com.dzc.webagent.a2ui.A2uiActionInput;
import com.dzc.webagent.a2ui.A2uiRunEvents;
import com.dzc.webagent.a2ui.A2uiSurfaces;
import com.dzc.webagent.a2ui.A2uiValidator;
import com.dzc.webagent.entity.ChatSession;
import com.dzc.webagent.entity.Message;
import com.dzc.webagent.entity.enums.MessageStatus;
import com.dzc.webagent.entity.ToolCall;
import com.dzc.webagent.exception.BizException;
import com.dzc.webagent.exception.ErrorCode;
import com.dzc.webagent.observability.RequestTraceContext;
import io.agentscope.core.agui.event.AguiEvent;
import io.agentscope.core.agui.model.AguiMessage;
import io.agentscope.core.agui.model.RunAgentInput;
import io.agentscope.core.agui.processor.AguiRequestProcessor;
import io.agentscope.core.agui.runtime.AguiRuntimeContextRequest;
import io.agentscope.core.util.JsonUtils;
import io.agentscope.harness.agent.HarnessAgent;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.reactor.v3_1.ContextPropagationOperator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.SignalType;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * 流式对话（AG-UI 1.0）：RunAgentInput → 官方 AguiRequestProcessor → AG-UI 事件流 → SSE，外加展示历史落库。
 * 帧协议就是 AG-UI 事件的 JSON（type 是大写事件名，如 RUN_STARTED / TEXT_MESSAGE_CONTENT / RUN_FINISHED / RUN_ERROR），
 * 事件映射全部由 agentscope-extensions-agui 完成，这里不写映射、不补自定义帧。
 * 对话上下文由 AgentScope 自管（服务端记忆）：客户端只需带本轮新增消息，带了全量历史也只取最后一轮之后的部分。
 * 同会话并发由两层保证：引擎对同 (userId, sessionId) 请求自动 FIFO 串行；
 * 这里再用 activeSessions 闸门直接拒绝同会话的第二条流，避免用户端排队等待。
 * 优雅停机（见 onContextClosed）：ContextClosedEvent 发布早于容器的优雅等待，关闭时主动中断在跑的会话，
 * agent 走协作式收尾 → RUN_FINISHED → SSE 请求自然结束，不必等到超时，半截回复照常落库为 stopped。
 * 客户端断开 SSE 即中断 agent（见 stop），半截回复照常落库。
 * 落库的不止正文与思考：工具调用过程（TOOL_CALL_* 一视同仁）、轮次结束状态（含中断标记）、
 * 思考起止时间一并落库，刷新后历史回放能还原「工作记录」区。
 * 另记一份块序列（思考 / 正文 / 工具调用按出现顺序）：一轮回复在界面上是「多条助手消息 × 有序部件」，
 * 回放要靠它按与实时一致的规则拆消息、排过程区；平铺的 content / thinking / tool_calls 还原不出来。
 * A2UI（画面）：工具调用的参数收齐后由 A2uiRunEvents 在 TOOL_CALL_END 之后插一帧 ACTIVITY_SNAPSHOT；
 * 用户在画面上的动作走 forwardedProps 的 a2uiAction 回传，包成一条用户消息喂给 agent；
 * 另落一条用户操作消息（kind=user_action）供前端显示与刷新恢复，这条消息不进模型上下文。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatService {

    /** 等待类工具名：ask_user 的 interrupt 是等用户回答，不算被停止（render_a2ui 即完成，不在内） */
    private static final String ASK_USER_TOOL = "ask_user";


    /** 会话归属校验与读写：run 前先确认该 sessionId 属于当前 userId */
    private final SessionService sessionService;
    /** AgentScope 宿主 agent：真正执行对话、上下文与工具调用，本服务只做编排与落库 */
    private final HarnessAgent agent;
    /** AG-UI 请求处理：抽取本轮新增消息，并把请求转成驱动 agent 的运行输入 */
    private final AguiRequestProcessor processor;
    /** A2UI 校验器：交给 A2uiRunEvents，校验 agent 产出的画面快照后再下发 */
    private final A2uiValidator a2uiValidator;
    /** OpenTelemetry：关闭时为 no-op，不为默认部署增加导出开销 */
    private final OpenTelemetry openTelemetry;

    /** 正在生成的会话 id → 用户 id（单实例内存闸门，够单机自用；值供优雅停机时按调用方身份中断 agent） */
    private final Map<String, String> activeSessions = new ConcurrentHashMap<>();

    public Flux<ServerSentEvent<String>> run(String userId, RunAgentInput input) {
        return run(userId, input, RequestTraceContext.disabled());
    }

    public Flux<ServerSentEvent<String>> run(String userId, RunAgentInput input, RequestTraceContext requestTrace) {
        // AG-UI 的 threadId 即会话 id：processor 把 RuntimeContext.sessionId 设为它，上下文落在同一会话
        String sessionId = input.getThreadId();
        ChatSession session = sessionService.owned(userId, sessionId);
        // A2UI 画面动作：forwardedProps 里带动作（新传输随 thread.append 的用户操作消息一起来）。
        // 按不可信文本对待，只转成消息内容
        A2uiActionInput.Extracted action = A2uiActionInput.extract(input.getForwardedProps());
        // 与 processor 实际喂给 agent 的输入保持一致：只认本轮新增消息
        RunAgentInput turn = processor.extractLatestUserMessage(input);
        String question = userText(turn);
        // 有动作即动作运行；新传输会同时带来用户操作消息（question），它只落库展示、不进模型上下文
        boolean actionRun = action != null;
        if (question == null && action == null && !turn.hasResume()) {
            throw new BizException(ErrorCode.EMPTY_MESSAGE);
        }
        if (activeSessions.putIfAbsent(sessionId, userId) != null) {
            throw new BizException(ErrorCode.SESSION_BUSY);
        }
        // 请求线程上（带 MDC 的 traceId / userId）记本轮开始；结束标记在 persist（流式回调线程）
        log.info("会话 {} 开始运行（用户 {}）", sessionId, userId);

        try {
            if (actionRun) {
                // 用户操作消息：起流前落库（断连/出错也有记录，顺序也在本轮回复之前）。
                // content 优先用客户端随动作带来的展示文本，旧传输没有消息时用服务端摘要兜底
                sessionService.recordUserAction(session, question != null ? question : action.summary(),
                        action.actionJson());
            } else if (question != null) {
                // 本轮用户发言：落库并喂给 agent（服务端记忆）
                sessionService.recordUserTurn(session, question);
            }

            // 本轮展示层累积：事件串行到达，doOnNext 写、doFinally 收口落库
            TurnCapture capture = new TurnCapture();
            // 一次运行一个实例：包住事件流插 ACTIVITY_SNAPSHOT，收集成功下发的画面记录供落库
            A2uiRunEvents a2uiEvents = new A2uiRunEvents(a2uiValidator);

            RequestTraceContext trace = requestTrace == null ? RequestTraceContext.disabled() : requestTrace;
            return Flux.defer(() -> {
                Context parentContext = parentContext(trace);
                Span span = openTelemetry.getTracer("com.dzc.webagent")
                        .spanBuilder("webagent.chat.run")
                        .setParent(parentContext)
                        .setAttribute("webagent.user.id", userId)
                        .setAttribute("webagent.session.id", sessionId)
                        .setAttribute("webagent.run.id", input.getRunId())
                        .startSpan();
                if (trace.traceId() != null) {
                    span.setAttribute("webagent.trace_id", trace.traceId());
                }

                try {
                    Flux<ServerSentEvent<String>> stream = processor.process(aguiRequest(userId, actionRun
                                    ? withInjectedAction(input, action.actionText()) : input))
                            .events()
                            .transformDeferred(a2uiEvents::attach)
                            .doOnNext(event -> {
                                // 块序列先记（观察者自己挑相关事件，其余忽略）：正文 / 思考 / 工具调用谁先谁后只在这里定
                                capture.blocks.observe(event);
                                // 增量先累积用于落库；事件本身由 AgentScope 的 JSON 编解码器序列化推给前端
                                if (event instanceof AguiEvent.TextMessageContent e) {
                                    capture.text.append(e.delta());
                                } else if (event instanceof AguiEvent.ReasoningMessageContent e) {
                                    // 首个思考增量到达即思考开始（回放显示思考耗时）
                                    if (capture.thinkingStartedAt == null) {
                                        capture.thinkingStartedAt = timestamp(e.timestamp());
                                    }
                                    capture.thinking.append(e.delta());
                                } else if (event instanceof AguiEvent.ReasoningMessageEnd e) {
                                    // 多个思考块时先到先得：第一个结束时刻即思考结束（与实时显示一致）
                                    if (capture.thinkingEndedAt == null) {
                                        capture.thinkingEndedAt = timestamp(e.timestamp());
                                    }
                                } else if (event instanceof AguiEvent.ReasoningEnd e) {
                                    if (capture.thinkingEndedAt == null) {
                                        capture.thinkingEndedAt = timestamp(e.timestamp());
                                    }
                                } else if (event instanceof AguiEvent.ToolCallStart
                                        || event instanceof AguiEvent.ToolCallArgs
                                        || event instanceof AguiEvent.ToolCallEnd
                                        || event instanceof AguiEvent.ToolCallResult) {
                                    capture.toolCalls.observe(event);
                                } else if (event instanceof AguiEvent.RunFinished finished
                                        && finished.outcome() instanceof AguiEvent.RunFinishedInterruptOutcome outcome) {
                                    // ask_user 等待回答与用户停止都带 interrupt outcome，状态推导时用工具名区分
                                    capture.interrupts = outcome.interrupts();
                                } else if (event instanceof AguiEvent.RunError e) {
                                    capture.errorSeen = true;
                                    span.setStatus(StatusCode.ERROR, "agent run error");
                                    log.warn("会话 {} 运行出错（{}）：{}", sessionId, e.code(), e.message());
                                }
                            })
                            // 帧体是 AG-UI 事件的 JSON，`data: ` 前缀由 Spring 写。不用 AguiEventEncoder.encodeToJson：
                            // 它自带一个前导空格，会和 Spring 7 的前缀叠成 `data:  {...}`
                            .map(event -> ServerSentEvent.builder(JsonUtils.getJsonCodec().toJson(event)).build())
                            // 客户端断开（停止按钮、刷新、关页、切换会话）即协作式中断，与官方 starter 的
                            // interrupt-on-disconnect 默认行为一致：否则 agent 会在后台空跑到结束
                            .doOnCancel(() -> {
                                log.info("会话 {} 客户端断开，请求中断 agent", sessionId);
                                agent.interrupt(userId, sessionId);
                            })
                            .doOnError(error -> {
                                span.recordException(error);
                                span.setStatus(StatusCode.ERROR, "chat stream error");
                            })
                            // 正常结束、出错、中断、取消都收口在这里：放闸门 + 把本轮生成的内容落库
                            .doFinally(signal -> {
                                MessageStatus status = deriveStatus(capture.errorSeen, capture.interrupts,
                                        capture.toolCalls, signal);
                                span.setAttribute("webagent.outcome", status.name().toLowerCase(Locale.ROOT));
                                if (status == MessageStatus.ERROR) {
                                    span.setStatus(StatusCode.ERROR, "agent run error");
                                } else {
                                    span.setStatus(StatusCode.OK);
                                }
                                span.end();
                                activeSessions.remove(sessionId);
                                persist(userId, sessionId, capture, a2uiEvents.records(), status);
                            });
                    // 与 AgentScope 的 OtelTracingMiddleware 使用同一传播机制，保证订阅线程切换后父子关系仍正确。
                    return ContextPropagationOperator.runWithContext(stream, span.storeInContext(parentContext));
                } catch (RuntimeException e) {
                    span.recordException(e);
                    span.setStatus(StatusCode.ERROR, "chat assembly error");
                    span.end();
                    activeSessions.remove(sessionId);
                    throw e;
                }
            });
        } catch (RuntimeException e) {
            // Flux 还没交出去就失败时 doFinally 不会执行，这里放闸门
            activeSessions.remove(sessionId);
            throw e;
        }
    }

    /**
     * 主动中断入口（/stop 端点）：协作式中断，在检查点停下并保存状态，下次续聊不丢上下文。
     * 前端的停止按钮走的是断开 SSE（见 run 里的 doOnCancel），两条路径最后都是这一个中断。
     */
    public void stop(String userId, String sessionId) {
        sessionService.owned(userId, sessionId);
        agent.interrupt(userId, sessionId);
    }

    /**
     * 优雅停机：ContextClosedEvent 在容器开始关闭时发布，早于 Tomcat 的 graceful 等待窗口
     * （spring.lifecycle.timeout-per-shutdown-phase，默认 30s）——这里先中断在跑的会话，
     * agent 协作式收尾并发出 RUN_FINISHED，SSE 请求自然结束，进程不必等满超时；
     * 半截回复经 doFinally 照常落库为 stopped。
     * 注意 taskkill //F 这类强杀不走容器关闭钩子，不会触发本方法（AGENTS.md「本机环境的坑」）。
     */
    @EventListener(ContextClosedEvent.class)
    public void onContextClosed() {
        if (activeSessions.isEmpty()) {
            return;
        }
        log.info("服务关闭：中断 {} 个进行中的会话 {}", activeSessions.size(), activeSessions.keySet());
        // Map.forEach 是 (key, value) = (sessionId, userId)，agent.interrupt 的参数序是 (userId, sessionId)
        activeSessions.forEach((sessionId, userId) -> agent.interrupt(userId, sessionId));
    }

    /**
     * 动作运行：丢弃客户端带来的消息（新传输随动作带来的用户操作消息只落库展示、不进模型上下文），
     * 换成注入的动作文本一条用户消息（processor 会把它当本轮最新发言喂给 agent）。
     */
    private static RunAgentInput withInjectedAction(RunAgentInput input, String actionText) {
        AguiMessage injected = AguiMessage.userMessage("a2ui-action-" + UUID.randomUUID(), actionText);
        return new RunAgentInput(input.getThreadId(), input.getRunId(), List.of(injected), input.getTools(),
                input.getContext(), input.getState(), input.getForwardedProps(), input.getResume());
    }

    /**
     * processor 只经 AguiRuntimeContextResolver 取调用方的 RuntimeContext（见 AgentConfig）：
     * 登录用户 id 放在请求的 nativeRequest 槽位里带过去，身份不取请求体。
     */
    private static AguiRuntimeContextRequest<String> aguiRequest(String userId, RunAgentInput input) {
        return AguiRuntimeContextRequest.<String>builder()
                .input(input)
                .transport(AguiRuntimeContextRequest.Transport.CUSTOM)
                .nativeRequest(userId)
                .build();
    }

    private static Context parentContext(RequestTraceContext trace) {
        return trace.hasParent()
                ? Context.current().with(Span.wrap(trace.spanContext()))
                : Context.current();
    }

    /** 本轮用户发言：有效输入里 user 消息的纯文本；没有或全为空白时返回 null */
    private static String userText(RunAgentInput turn) {
        String text = turn.getMessages().stream()
                .filter(AguiMessage::isUserMessage)
                .map(AguiMessage::getTextContent)
                .filter(Objects::nonNull)
                .collect(Collectors.joining("\n"));
        return text.isBlank() ? null : text;
    }

    /**
     * 本轮结束状态推导（按优先级，供落库的 messages.status）：
     * 1. 出现 RUN_ERROR → error（与 RUN_FINISHED 互斥，放最前属防御）
     * 2. RUN_FINISHED 带 interrupt outcome 且存在非等待类中断 → stopped。
     *    等待类判定：Interrupt.toolCallId() 对照收集器里的工具名，ask_user → 等待用户回答不算停止；
     *    toolCallId 为空或对应其他工具 → 用户停止。不要猜 reason 字符串
     * 3. 流信号是 ON_CANCEL（断连即中断，停止按钮 / 刷新 / 关页）→ stopped
     * 4. 其余 → completed
     */
    static MessageStatus deriveStatus(boolean errorSeen, List<AguiEvent.Interrupt> interrupts,
                               ToolCallRecorder recorder, SignalType signal) {
        if (errorSeen) {
            return MessageStatus.ERROR;
        }
        boolean stopped = interrupts != null && interrupts.stream()
                .anyMatch(i -> !isWaitingForUser(i, recorder));
        if (stopped) {
            return MessageStatus.STOPPED;
        }
        if (signal == SignalType.CANCEL) {
            return MessageStatus.STOPPED;
        }
        return MessageStatus.COMPLETED;
    }

    /** 等待类中断：toolCallId 对应 ask_user 调用；toolCallId 为空或对应其他工具都不是等待 */
    private static boolean isWaitingForUser(AguiEvent.Interrupt interrupt, ToolCallRecorder recorder) {
        return ASK_USER_TOOL.equals(recorder.toolNameOf(interrupt.toolCallId()));
    }

    /** 事件时间戳兜底当前时刻：适配器一般都填毫秒，判空以防万一 */
    private static long timestamp(Long ts) {
        return ts != null ? ts : System.currentTimeMillis();
    }

    /**
     * 一轮运行的展示层累积：事件串行到达，doOnNext 串行写、doFinally 收口读出落库。
     * 正文、思考全文之外还有：工具调用过程（ToolCallRecorder）、思考起止时间、
     * RUN_FINISHED 的 interrupt 暂存、RunError 标记——状态推导与落库全靠这些；
     * 块序列（TurnBlockRecorder）记三者的先后，回放按它还原消息拆分。
     */
    private static final class TurnCapture {
        final StringBuilder text = new StringBuilder();
        final StringBuilder thinking = new StringBuilder();
        final ToolCallRecorder toolCalls = new ToolCallRecorder();
        final TurnBlockRecorder blocks = new TurnBlockRecorder();
        Long thinkingStartedAt;
        Long thinkingEndedAt;
        List<AguiEvent.Interrupt> interrupts;
        boolean errorSeen;
    }

    /**
     * 流结束时把本轮生成的助手消息（含工具调用过程）落库：正常结束、中断、取消、出错都走这里。
     * 正文、思考、工具调用、画面记录任一非空即落库；只有画面时 content 存空串；
     * 仅思考被中断的轮次也落库（content 空串 + status=stopped），刷新后思考块与已停止标记都还在。
     */
    private void persist(String userId, String sessionId, TurnCapture capture,
                         List<A2uiSurfaces.Rendered> a2uiRecords, MessageStatus status) {
        List<ToolCall> toolCalls = capture.toolCalls.calls();
        if (capture.text.isEmpty() && capture.thinking.isEmpty() && toolCalls.isEmpty() && a2uiRecords.isEmpty()) {
            return;
        }
        String a2uiJson = a2uiRecords.isEmpty() ? null : JsonMapper.builder().build().writeValueAsString(a2uiRecords);
        Message saved = sessionService.insertAssistant(sessionId, capture.text.toString(),
                capture.thinking.isEmpty() ? null : capture.thinking.toString(), a2uiJson, status,
                capture.thinkingStartedAt, capture.thinkingEndedAt, toolCalls, capture.blocks.blocks());
        // 本轮结束标记。INFO：跑在流式回调线程上没有 MDC，traceId 带不上，靠 sessionId 关联（参数里显式带上 userId）
        log.info("会话 {}（用户 {}）助手消息已落库 {}（工具 {} 项，画面 {} 项，状态 {}）",
                sessionId, userId, saved.getId(), toolCalls.size(), a2uiRecords.size(), status);
    }
}
