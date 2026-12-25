package com.dzc.webagent.a2a;

import io.agentscope.core.event.AgentEventEmitter;
import io.agentscope.core.event.CustomEvent;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.permission.PermissionDecision;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.tool.ToolBase;
import io.agentscope.core.tool.ToolCallParam;
import org.a2aproject.sdk.client.http.JdkA2AHttpClient;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransport;
import org.a2aproject.sdk.spec.A2AClientException;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.a2aproject.sdk.spec.Artifact;
import org.a2aproject.sdk.spec.EventKind;
import org.a2aproject.sdk.spec.Message;
import org.a2aproject.sdk.spec.MessageSendConfiguration;
import org.a2aproject.sdk.spec.MessageSendParams;
import org.a2aproject.sdk.spec.Part;
import org.a2aproject.sdk.spec.StreamingEventKind;
import org.a2aproject.sdk.spec.Task;
import org.a2aproject.sdk.spec.TaskArtifactUpdateEvent;
import org.a2aproject.sdk.spec.TaskState;
import org.a2aproject.sdk.spec.TaskStatusUpdateEvent;
import org.a2aproject.sdk.spec.TextPart;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * 通用 A2A 委派：把任务交给 Nacos 名单里登记的远端智能体，等待完成后回传其文本结果。
 * 出站地址永远由服务端目录决定，模型只能指定登记名；远端回答是自由文本，只约束总量。
 */
public final class A2aDelegateTool extends ToolBase {

    public static final String NAME = "a2a_delegate";
    /** AG-UI CUSTOM 事件名：远端流式思考/正文增量，前端按 toolCallId 挂到工具行下。 */
    public static final String PROGRESS_EVENT = "a2a.progress";
    /** 远端 artifact.metadata.channel 约定：推理过程与最终回答。 */
    static final String REASONING_CHANNEL = "reasoning";
    static final String ANSWER_CHANNEL = "answer";
    /** 回答总量上限，超长截断不拒收（对端是 LLM 生成的自由文本）。 */
    static final int MAX_ANSWER_CHARS = 2000;
    /** 远端可能是 LLM 工具循环，比单笔接口调用慢；超时只结束本地等待，不代表远端任务已取消。 */
    static final Duration TIMEOUT = Duration.ofSeconds(20);

    private final A2aAgentCatalog catalog;
    private final HttpClient http;

    /** 调用方持有并关闭 HTTP 客户端；目标接口每次调用按目录快照构建，用完即弃。 */
    public A2aDelegateTool(A2aAgentCatalog catalog, HttpClient http) {
        super(ToolBase.builder().name(NAME)
                .description("把任务委派给登记在案的远端 A2A 智能体，等待对方完成后返回其文本结果；"
                        + "可用 agent 名单见系统提示 <a2a_remote_agents>。")
                .inputSchema(Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "agent", Map.of("type", "string",
                                        "description", "目标智能体的登记名，只能取系统提示 <a2a_remote_agents> 名单里列出的名字"),
                                "task", Map.of("type", "string",
                                        "description", "委派给对方的完整任务描述，一句话说清要对方做什么")),
                        "required", List.of("agent", "task"),
                        "additionalProperties", false))
                // 委派原则上可能触发远端写操作，不谎报只读；不同远端之间并发安全
                .readOnly(false).concurrencySafe(true));
        this.catalog = catalog;
        this.http = http;
    }

    @Override
    public Mono<PermissionDecision> checkPermissions(Map<String, Object> input, PermissionContextState context) {
        return Mono.just(PermissionDecision.allow("委派任务给已登记的远端智能体"));
    }

    @Override
    public Mono<ToolResultBlock> callAsync(ToolCallParam param) {
        var context = param.getRuntimeContext();
        if (context == null || context.getUserId() == null || context.getUserId().isBlank()
                || context.getSessionId() == null || context.getSessionId().isBlank()) {
            return Mono.just(ToolResultBlock.error("缺少登录用户或会话"));
        }
        var input = param.getInput();
        if (input.size() != 2 || !(input.get("agent") instanceof String agent) || agent.isBlank()
                || !(input.get("task") instanceof String task) || task.isBlank()) {
            return Mono.just(ToolResultBlock.error("只接受非空的 agent 与 task 两个参数，出站地址由服务端决定"));
        }
        String toolCallId = param.getToolUseBlock() != null ? param.getToolUseBlock().getId() : null;
        return Mono.deferContextual(ctxView -> {
            AgentEventEmitter eventEmitter = AgentEventEmitter.fromContext(ctxView).orElse(null);
            Consumer<RemoteChunk> progress = eventEmitter == null
                    ? chunk -> { }
                    : chunk -> eventEmitter.emit(new CustomEvent(PROGRESS_EVENT, Map.of(
                            "toolCallId", toolCallId == null ? "" : toolCallId,
                            "agent", agent,
                            "channel", chunk.channel(),
                            "delta", chunk.delta())));
            return Mono.fromCallable(() -> delegate(agent, task, progress))
                    .subscribeOn(Schedulers.boundedElastic())
                    .timeout(TIMEOUT)
                    .onErrorReturn(TimeoutException.class, ToolResultBlock.error("远端智能体响应超时"))
                    .onErrorReturn(A2AClientException.class, ToolResultBlock.error("远端智能体调用失败"))
                    .onErrorReturn(IllegalArgumentException.class, ToolResultBlock.error("远端智能体接口不可用"));
        });
    }

    private ToolResultBlock delegate(String agent, String task, Consumer<RemoteChunk> progress)
            throws A2AClientException, TimeoutException {
        AgentCard card;
        try {
            card = catalog.snapshot().get(agent);
        } catch (RuntimeException exception) {
            return ToolResultBlock.error("远端名单暂时不可用（Nacos 未响应），请稍后重试");
        }
        if (card == null) {
            String available = catalog.snapshot().keySet().stream().sorted().collect(Collectors.joining("、"));
            return ToolResultBlock.error(available.isEmpty()
                    ? "没有可委派的远端智能体（远端名单为空）"
                    : "未登记的智能体 " + agent + "，当前可选：" + available);
        }
        var message = Message.builder().role(Message.Role.ROLE_USER).parts(new TextPart(task)).build();
        var params = MessageSendParams.builder().message(message)
                .configuration(MessageSendConfiguration.builder()
                        .acceptedOutputModes(List.of("text/plain")).returnImmediately(false).build())
                .build();
        // 目录快照里只会有过筛的 1.0 JSONRPC 接口；SDK 负责生成消息 ID、版本头和 JSON-RPC 信封
        AgentInterface endpoint = card.supportedInterfaces().getFirst();
        var transport = new JSONRPCTransport(new JdkA2AHttpClient(http), null, endpoint, List.of());
        if (card.capabilities() != null && card.capabilities().streaming()) {
            return delegateStreaming(agent, transport, params, progress);
        }
        EventKind result = transport.sendMessage(params, null);
        return toResult(agent, result);
    }

    /** 卡片声明 streaming=true 时走 SendStreamingMessage：思考/正文增量实时上报，完整回答仍作为工具结果返回。 */
    private ToolResultBlock delegateStreaming(String agent, JSONRPCTransport transport, MessageSendParams params,
            Consumer<RemoteChunk> progress) throws A2AClientException, TimeoutException {
        StreamingCollector collector = new StreamingCollector(progress);
        transport.sendMessageStreaming(params, collector::onEvent, collector::onTerminal, null);
        try {
            if (!collector.await(TIMEOUT.toMillis())) {
                throw new TimeoutException("等待 A2A 流式响应超时");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new A2AClientException("等待 A2A 流式响应时被中断", exception);
        }
        if (collector.failure() != null) {
            throw new A2AClientException("远端智能体流式调用失败", collector.failure());
        }
        if (!collector.seenEvent()) {
            return ToolResultBlock.error("远端没有返回可用的结果");
        }
        TaskState state = collector.taskState();
        if (state != null && state != TaskState.TASK_STATE_COMPLETED) {
            return ToolResultBlock.error(stateMessage(state));
        }
        String answer = collector.answer();
        if (answer.isEmpty()) {
            return ToolResultBlock.error("远端没有返回文本结果");
        }
        return ToolResultBlock.text(agent + "：" + truncate(answer));
    }

    /** 截断远端自由文本回答，保持与阻塞路径同一上限。 */
    private static String truncate(String answer) {
        return answer.length() > MAX_ANSWER_CHARS
                ? answer.substring(0, MAX_ANSWER_CHARS) + "…（已截断）"
                : answer;
    }

    /** 远端增量：channel 取 reasoning / answer，delta 是本次到达的文本片段。 */
    record RemoteChunk(String channel, String delta) {
    }

    /**
     * 流式消费者：按 artifactId 与 append 合并回答，思考通道只上报不进入工具结果；
     * 终态由 SDK 回调 errorConsumer（正常结束为 null）触发完成计数。
     */
    private static final class StreamingCollector {

        private final Consumer<RemoteChunk> progress;
        private final CountDownLatch done = new CountDownLatch(1);
        private final Map<String, StringBuilder> answerByArtifact = new LinkedHashMap<>();
        private final StringBuilder fallbackAnswer = new StringBuilder();
        private final AtomicReference<Throwable> failure = new AtomicReference<>();
        private volatile TaskState taskState;
        private volatile boolean seenEvent;

        StreamingCollector(Consumer<RemoteChunk> progress) {
            this.progress = progress;
        }

        synchronized void onEvent(StreamingEventKind event) {
            if (event instanceof TaskArtifactUpdateEvent update) {
                seenEvent = true;
                Artifact artifact = update.artifact();
                String channel = channelOf(artifact);
                String text = textOfParts(artifact.parts());
                if (text.isEmpty()) {
                    return;
                }
                if (ANSWER_CHANNEL.equals(channel)) {
                    String artifactId = artifact.artifactId() == null ? "" : artifact.artifactId();
                    if (!Boolean.TRUE.equals(update.append())) {
                        answerByArtifact.put(artifactId, new StringBuilder());
                    }
                    answerByArtifact.computeIfAbsent(artifactId, ignored -> new StringBuilder()).append(text);
                }
                progress.accept(new RemoteChunk(channel, text));
            } else if (event instanceof TaskStatusUpdateEvent update) {
                seenEvent = true;
                taskState = update.status().state();
            } else if (event instanceof Task task) {
                seenEvent = true;
                taskState = task.status().state();
                if (task.status().state() == TaskState.TASK_STATE_COMPLETED && task.artifacts() != null) {
                    for (Artifact artifact : task.artifacts()) {
                        if (!ANSWER_CHANNEL.equals(channelOf(artifact))) {
                            continue;
                        }
                        String text = joinTextParts(artifact.parts());
                        if (!text.isEmpty() && fallbackAnswer.length() == 0) {
                            fallbackAnswer.append(text);
                        }
                    }
                }
            } else if (event instanceof Message message && message.role() == Message.Role.ROLE_AGENT) {
                seenEvent = true;
                String text = joinTextParts(message.parts());
                if (!text.isEmpty()) {
                    fallbackAnswer.append(text);
                }
            }
        }

        void onTerminal(Throwable error) {
            if (error != null) {
                failure.compareAndSet(null, error);
            }
            done.countDown();
        }

        boolean await(long timeoutMillis) throws InterruptedException {
            return done.await(timeoutMillis, TimeUnit.MILLISECONDS);
        }

        Throwable failure() {
            return failure.get();
        }

        boolean seenEvent() {
            return seenEvent;
        }

        TaskState taskState() {
            return taskState;
        }

        synchronized String answer() {
            StringJoiner joiner = new StringJoiner("\n");
            for (StringBuilder answer : answerByArtifact.values()) {
                if (!answer.isEmpty()) {
                    joiner.add(answer.toString());
                }
            }
            if (joiner.length() > 0) {
                return joiner.toString();
            }
            return fallbackAnswer.toString();
        }

        /** artifact.metadata.channel：reasoning 归思考，其余（含 null/answer）归正文。 */
        private static String channelOf(Artifact artifact) {
            Map<String, Object> metadata = artifact.metadata();
            Object channel = metadata == null ? null : metadata.get("channel");
            return REASONING_CHANNEL.equals(channel) ? REASONING_CHANNEL : ANSWER_CHANNEL;
        }

        /** 同一事件内的多段文本直接拼接，保留模型增量原始空白。 */
        private static String textOfParts(List<Part<?>> parts) {
            if (parts == null || parts.isEmpty()) {
                return "";
            }
            StringBuilder text = new StringBuilder();
            for (Part<?> part : parts) {
                if (part instanceof TextPart textPart && textPart.text() != null) {
                    text.append(textPart.text());
                }
            }
            return text.toString();
        }

        private static String joinTextParts(List<Part<?>> parts) {
            if (parts == null || parts.isEmpty()) {
                return "";
            }
            StringJoiner joiner = new StringJoiner("\n");
            for (Part<?> part : parts) {
                if (part instanceof TextPart textPart && textPart.text() != null && !textPart.text().isBlank()) {
                    joiner.add(textPart.text().strip());
                }
            }
            return joiner.toString();
        }
    }

    /** 只接受 agent 文本消息或已完成任务；其余状态给受控错误，不把追问或半成品当答案。 */
    private ToolResultBlock toResult(String agent, EventKind result) {
        List<Part<?>> parts;
        if (result instanceof Message reply && reply.role() == Message.Role.ROLE_AGENT) {
            parts = reply.parts();
        } else if (result instanceof Task task) {
            TaskState state = task.status().state();
            if (state != TaskState.TASK_STATE_COMPLETED) {
                return ToolResultBlock.error(stateMessage(state));
            }
            parts = new ArrayList<>();
            if (task.artifacts() != null) {
                for (Artifact artifact : task.artifacts()) {
                    if (artifact.parts() != null) {
                        parts.addAll(artifact.parts());
                    }
                }
            }
        } else {
            return ToolResultBlock.error("远端没有返回可用的结果");
        }
        String answer = joinText(parts);
        if (answer.isEmpty()) {
            return ToolResultBlock.error("远端没有返回文本结果");
        }
        return ToolResultBlock.text(agent + "：" + answer);
    }

    /** 按枚举值给受控中文错误；不区分失败细节，避免把远端内部信息透给主模型。 */
    private static String stateMessage(TaskState state) {
        return switch (state) {
            case TASK_STATE_SUBMITTED, TASK_STATE_WORKING -> "远端任务尚未完成，没有可用结果";
            case TASK_STATE_INPUT_REQUIRED -> "远端要求补充输入，本工具暂不支持多轮";
            case TASK_STATE_AUTH_REQUIRED -> "远端要求认证，本工具暂不支持";
            case TASK_STATE_FAILED -> "远端任务执行失败";
            case TASK_STATE_REJECTED -> "远端拒绝了该任务";
            case TASK_STATE_CANCELED -> "远端任务已取消";
            default -> "远端任务处于未知状态，没有可用结果";
        };
    }

    /** 拼接全部非空 TextPart；总量超上限时截断并标注，非文本 Part 忽略。 */
    private static String joinText(List<Part<?>> parts) {
        StringJoiner joiner = new StringJoiner("\n");
        for (Part<?> part : parts) {
            if (part instanceof TextPart textPart && !textPart.text().isBlank()) {
                joiner.add(textPart.text().strip());
            }
        }
        String joined = joiner.toString();
        return joined.length() > MAX_ANSWER_CHARS
                ? joined.substring(0, MAX_ANSWER_CHARS) + "…（已截断）"
                : joined;
    }
}
