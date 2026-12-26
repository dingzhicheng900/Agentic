package com.dzc.mastercontrol.a2a;

import lombok.extern.slf4j.Slf4j;
import org.a2aproject.sdk.compat03.A2A_v0_3;
import org.a2aproject.sdk.compat03.client.ClientEvent_v0_3;
import org.a2aproject.sdk.compat03.client.Client_v0_3;
import org.a2aproject.sdk.compat03.client.MessageEvent_v0_3;
import org.a2aproject.sdk.compat03.client.TaskEvent_v0_3;
import org.a2aproject.sdk.compat03.client.TaskUpdateEvent_v0_3;
import org.a2aproject.sdk.compat03.client.config.ClientConfig_v0_3;
import org.a2aproject.sdk.compat03.client.transport.jsonrpc.JSONRPCTransportConfigBuilder_v0_3;
import org.a2aproject.sdk.compat03.client.transport.jsonrpc.JSONRPCTransport_v0_3;
import org.a2aproject.sdk.compat03.spec.A2AClientError_v0_3;
import org.a2aproject.sdk.compat03.spec.A2AClientException_v0_3;
import org.a2aproject.sdk.compat03.spec.AgentCard_v0_3;
import org.a2aproject.sdk.compat03.spec.Artifact_v0_3;
import org.a2aproject.sdk.compat03.spec.Part_v0_3;
import org.a2aproject.sdk.compat03.spec.TaskArtifactUpdateEvent_v0_3;
import org.a2aproject.sdk.compat03.spec.TaskState_v0_3;
import org.a2aproject.sdk.compat03.spec.TaskStatusUpdateEvent_v0_3;
import org.a2aproject.sdk.compat03.spec.Task_v0_3;
import org.a2aproject.sdk.compat03.spec.TextPart_v0_3;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** 官方 A2A 0.3 compat 客户端适配：发现 0.3 卡片并流式消费 artifact 增量。 */
@Slf4j
@Component
public class RemoteAgentClient030 implements RemoteAgentClient {

    private static final String PROTOCOL = "0.3";
    private static final Duration TIMEOUT = Duration.ofSeconds(60);

    @Override
    public String protocol() {
        return PROTOCOL;
    }

    @Override
    public String ask(String baseUrl, String task, Consumer<RemoteChunk> progress) {
        AgentCard_v0_3 card = resolveCard(baseUrl);
        if (card.protocolVersion() == null || !card.protocolVersion().startsWith("0.3")) {
            throw new RemoteAgentException("远端智能体协议版本不匹配：期望 0.3，实际 " + card.protocolVersion());
        }
        StringBuilder answer = new StringBuilder();
        CountDownLatch done = new CountDownLatch(1);
        AtomicBoolean completed = new AtomicBoolean(false);
        AtomicReference<String> failure = new AtomicReference<>();
        Client_v0_3 client;
        try {
            client = Client_v0_3.builder(card)
                    .withTransport(JSONRPCTransport_v0_3.class, new JSONRPCTransportConfigBuilder_v0_3())
                    .clientConfig(ClientConfig_v0_3.builder()
                            .setStreaming(true)
                            .setAcceptedOutputModes(List.of("text/plain"))
                            .build())
                    .streamingErrorHandler(error -> {
                        if (error != null) {
                            failure.set("远端智能体调用失败");
                        } else if (!completed.get() && failure.get() == null) {
                            failure.set("远端智能体调用失败");
                        }
                        done.countDown();
                    })
                    .addConsumer((event, agentCard) -> handleEvent(event, answer, progress, completed, failure, done))
                    .build();
        } catch (A2AClientException_v0_3 exception) {
            log.warn("A2A 0.3 客户端创建失败 baseUrl={} error={}", baseUrl, exception.getMessage());
            throw new RemoteAgentException("远端智能体调用失败");
        }
        try {
            client.sendMessage(A2A_v0_3.toUserMessage(task));
        } catch (A2AClientException_v0_3 exception) {
            log.warn("A2A 0.3 远端调用失败 baseUrl={} error={}", baseUrl, exception.getMessage());
            throw new RemoteAgentException("远端智能体调用失败");
        } finally {
            client.close();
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

    private AgentCard_v0_3 resolveCard(String baseUrl) {
        try {
            return A2A_v0_3.getAgentCard(baseUrl);
        } catch (A2AClientError_v0_3 exception) {
            log.warn("A2A 0.3 卡片发现失败 baseUrl={} error={}", baseUrl, exception.getMessage());
            throw new RemoteAgentException("远端智能体卡片发现失败");
        }
    }

    private static void handleEvent(ClientEvent_v0_3 event, StringBuilder answer, Consumer<RemoteChunk> progress,
            AtomicBoolean completed, AtomicReference<String> failure, CountDownLatch done) {
        if (event instanceof TaskUpdateEvent_v0_3 update) {
            if (update.getUpdateEvent() instanceof TaskArtifactUpdateEvent_v0_3 artifactUpdate) {
                Artifact_v0_3 artifact = artifactUpdate.artifact();
                String channel = channelOf(artifact.metadata());
                String delta = textOf(artifact.parts());
                if (!delta.isEmpty()) {
                    if (RemoteChunk.ANSWER.equals(channel)) {
                        answer.append(delta);
                    }
                    progress.accept(new RemoteChunk(channel, delta));
                }
            } else if (update.getUpdateEvent() instanceof TaskStatusUpdateEvent_v0_3 status) {
                TaskState_v0_3 state = status.status().state();
                if (state == TaskState_v0_3.FAILED || state == TaskState_v0_3.CANCELED) {
                    failure.set("远端智能体任务失败");
                }
                if (status.isFinal()) {
                    completed.set(true);
                    done.countDown();
                }
            }
            return;
        }
        if (event instanceof TaskEvent_v0_3 taskEvent) {
            Task_v0_3 task = taskEvent.getTask();
            if (task.status().state() == TaskState_v0_3.FAILED) {
                failure.set("远端智能体任务失败");
            }
            if (task.status().state().isFinal()) {
                completed.set(true);
                done.countDown();
            }
            return;
        }
        if (event instanceof MessageEvent_v0_3 messageEvent) {
            String delta = textOf(messageEvent.getMessage().parts());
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

    private static String textOf(List<Part_v0_3<?>> parts) {
        StringBuilder text = new StringBuilder();
        if (parts != null) {
            for (Part_v0_3<?> part : parts) {
                if (part instanceof TextPart_v0_3 textPart) {
                    text.append(textPart.text());
                }
            }
        }
        return text.toString();
    }

    private static void await(CountDownLatch done, String baseUrl) {
        try {
            if (!done.await(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                log.warn("A2A 0.3 远端响应超时 baseUrl={}", baseUrl);
                throw new RemoteAgentException("远端智能体响应超时");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new RemoteAgentException("远端智能体调用被中断");
        }
    }
}
