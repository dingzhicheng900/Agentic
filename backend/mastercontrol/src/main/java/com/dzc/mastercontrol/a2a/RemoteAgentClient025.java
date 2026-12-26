package com.dzc.mastercontrol.a2a;

import io.a2a.client.A2ACardResolver;
import io.a2a.client.A2AClient;
import io.a2a.http.JdkA2AHttpClient;
import io.a2a.spec.A2AClientError;
import io.a2a.spec.A2AServerException;
import io.a2a.spec.AgentCard;
import io.a2a.spec.Artifact;
import io.a2a.spec.JSONRPCError;
import io.a2a.spec.Message;
import io.a2a.spec.MessageSendConfiguration;
import io.a2a.spec.MessageSendParams;
import io.a2a.spec.Part;
import io.a2a.spec.StreamingEventKind;
import io.a2a.spec.Task;
import io.a2a.spec.TaskArtifactUpdateEvent;
import io.a2a.spec.TaskState;
import io.a2a.spec.TaskStatusUpdateEvent;
import io.a2a.spec.TextPart;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** 官方 A2A 0.2.5 客户端适配：发现卡片、校验协议版本、流式消费 artifact 增量。 */
@Slf4j
@Component
public class RemoteAgentClient025 implements RemoteAgentClient {

    private static final String PROTOCOL = "0.2.5";
    private static final String CARD_PATH = "/.well-known/agent.json";
    private static final Duration TIMEOUT = Duration.ofSeconds(60);

    @Override
    public String protocol() {
        return PROTOCOL;
    }

    @Override
    public String ask(String baseUrl, String task, Consumer<RemoteChunk> progress) {
        AgentCard card = resolveCard(baseUrl);
        if (!PROTOCOL.equals(card.protocolVersion())) {
            throw new RemoteAgentException("远端智能体协议版本不匹配：期望 0.2.5，实际 " + card.protocolVersion());
        }
        A2AClient client = new A2AClient(card);
        Message message = new Message.Builder()
                .role(Message.Role.USER)
                .parts(new TextPart(task))
                .build();
        MessageSendParams params = new MessageSendParams.Builder()
                .message(message)
                .configuration(new MessageSendConfiguration.Builder()
                        .acceptedOutputModes(List.of("text/plain"))
                        .blocking(false)
                        .build())
                .build();

        StringBuilder answer = new StringBuilder();
        CountDownLatch done = new CountDownLatch(1);
        AtomicBoolean completed = new AtomicBoolean(false);
        AtomicReference<String> failure = new AtomicReference<>();
        try {
            client.sendStreamingMessage(params, event -> handleEvent(event, answer, progress, completed, failure, done),
                    error -> {
                        failure.set(errorMessage(error));
                        done.countDown();
                    },
                    () -> {
                        // 官方 0.2.5 客户端在终态事件后取消 SSE future，会触发一次 failureHandler，属正常收尾。
                        if (!completed.get() && failure.get() == null) {
                            failure.set("远端智能体调用失败");
                        }
                        done.countDown();
                    });
        } catch (A2AServerException exception) {
            log.warn("A2A 0.2.5 远端调用失败 baseUrl={} error={}", baseUrl, exception.getMessage());
            throw new RemoteAgentException("远端智能体调用失败");
        }
        await(done, baseUrl);
        if (failure.get() != null) {
            throw new RemoteAgentException(failure.get());
        }
        if (answer.isEmpty()) {
            throw new RemoteAgentException("远端智能体未返回正文");
        }
        return answer.toString();
    }

    private AgentCard resolveCard(String baseUrl) {
        try {
            return new A2ACardResolver(new JdkA2AHttpClient(), baseUrl, CARD_PATH).getAgentCard();
        } catch (A2AClientError exception) {
            log.warn("A2A 0.2.5 卡片发现失败 baseUrl={} error={}", baseUrl, exception.getMessage());
            throw new RemoteAgentException("远端智能体卡片发现失败");
        }
    }

    private static void handleEvent(StreamingEventKind event, StringBuilder answer, Consumer<RemoteChunk> progress,
            AtomicBoolean completed, AtomicReference<String> failure, CountDownLatch done) {
        if (event instanceof TaskArtifactUpdateEvent update) {
            Artifact artifact = update.getArtifact();
            String channel = channelOf(artifact.metadata());
            String delta = textOf(artifact.parts());
            if (!delta.isEmpty()) {
                if (RemoteChunk.ANSWER.equals(channel)) {
                    answer.append(delta);
                }
                progress.accept(new RemoteChunk(channel, delta));
            }
            return;
        }
        if (event instanceof TaskStatusUpdateEvent status) {
            TaskState state = status.getStatus().state();
            if (state == TaskState.FAILED || state == TaskState.CANCELED) {
                failure.set("远端智能体任务失败");
            }
            if (status.isFinal()) {
                completed.set(true);
                done.countDown();
            }
            return;
        }
        if (event instanceof Task task) {
            if (task.getStatus() != null && task.getStatus().state() == TaskState.FAILED) {
                failure.set("远端智能体任务失败");
            }
            if (task.getStatus() != null && task.getStatus().state().isFinal()) {
                completed.set(true);
                done.countDown();
            }
            return;
        }
        if (event instanceof Message message) {
            String delta = textOf(message.getParts());
            if (!delta.isEmpty()) {
                answer.append(delta);
                progress.accept(new RemoteChunk(RemoteChunk.ANSWER, delta));
            }
            completed.set(true);
            done.countDown();
        }
    }

    private static String channelOf(Map<String, Object> metadata) {
        if (metadata == null || metadata.get("channel") == null) {
            return RemoteChunk.ANSWER;
        }
        String channel = String.valueOf(metadata.get("channel"));
        return RemoteChunk.REASONING.equals(channel) ? RemoteChunk.REASONING : RemoteChunk.ANSWER;
    }

    private static String textOf(List<Part<?>> parts) {
        StringBuilder text = new StringBuilder();
        if (parts != null) {
            for (Part<?> part : parts) {
                if (part instanceof TextPart textPart) {
                    text.append(textPart.getText());
                }
            }
        }
        return text.toString();
    }

    private static String errorMessage(JSONRPCError error) {
        if (error == null) {
            return "远端智能体调用失败";
        }
        return "远端智能体返回错误：" + error.getMessage();
    }

    private static void await(CountDownLatch done, String baseUrl) {
        try {
            if (!done.await(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                log.warn("A2A 0.2.5 远端响应超时 baseUrl={}", baseUrl);
                throw new RemoteAgentException("远端智能体响应超时");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new RemoteAgentException("远端智能体调用被中断");
        }
    }
}
