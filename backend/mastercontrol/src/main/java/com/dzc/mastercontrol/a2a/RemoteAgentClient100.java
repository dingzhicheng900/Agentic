package com.dzc.mastercontrol.a2a;

import lombok.extern.slf4j.Slf4j;
import org.a2aproject.sdk.A2A;
import org.a2aproject.sdk.client.Client;
import org.a2aproject.sdk.client.ClientEvent;
import org.a2aproject.sdk.client.MessageEvent;
import org.a2aproject.sdk.client.TaskEvent;
import org.a2aproject.sdk.client.TaskUpdateEvent;
import org.a2aproject.sdk.client.config.ClientConfig;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransport;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransportConfigBuilder;
import org.a2aproject.sdk.spec.A2AClientError;
import org.a2aproject.sdk.spec.A2AClientException;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.a2aproject.sdk.spec.Artifact;
import org.a2aproject.sdk.spec.Message;
import org.a2aproject.sdk.spec.Part;
import org.a2aproject.sdk.spec.Task;
import org.a2aproject.sdk.spec.TaskArtifactUpdateEvent;
import org.a2aproject.sdk.spec.TaskState;
import org.a2aproject.sdk.spec.TaskStatusUpdateEvent;
import org.a2aproject.sdk.spec.TextPart;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** 官方 A2A 1.0 客户端适配：发现 1.0 卡片并流式消费 artifact 增量。 */
@Slf4j
@Component
public class RemoteAgentClient100 implements RemoteAgentClient {

    private static final String PROTOCOL = "1.0";
    private static final Duration TIMEOUT = Duration.ofSeconds(60);

    @Override
    public String protocol() {
        return PROTOCOL;
    }

    @Override
    public String ask(String baseUrl, String task, Consumer<RemoteChunk> progress) {
        AgentCard card = resolveCard(baseUrl);
        if (!declaresProtocol(card, PROTOCOL)) {
            throw new RemoteAgentException("远端智能体协议版本不匹配：期望 1.0，实际 " + declaredVersion(card));
        }
        StringBuilder answer = new StringBuilder();
        CountDownLatch done = new CountDownLatch(1);
        AtomicBoolean completed = new AtomicBoolean(false);
        AtomicReference<String> failure = new AtomicReference<>();
        Client client;
        try {
            client = Client.builder(card)
                    .withTransport(JSONRPCTransport.class, new JSONRPCTransportConfigBuilder())
                    .clientConfig(new ClientConfig.Builder()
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
        } catch (A2AClientException exception) {
            log.warn("A2A 1.0 客户端创建失败 baseUrl={} error={}", baseUrl, exception.getMessage());
            throw new RemoteAgentException("远端智能体调用失败");
        }
        try {
            client.sendMessage(A2A.toUserMessage(task));
        } catch (A2AClientException exception) {
            log.warn("A2A 1.0 远端调用失败 baseUrl={} error={}", baseUrl, exception.getMessage());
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

    private AgentCard resolveCard(String baseUrl) {
        try {
            return A2A.getAgentCard(baseUrl);
        } catch (A2AClientError exception) {
            log.warn("A2A 1.0 卡片发现失败 baseUrl={} error={}", baseUrl, exception.getMessage());
            throw new RemoteAgentException("远端智能体卡片发现失败");
        }
    }

    private static boolean declaresProtocol(AgentCard card, String expected) {
        return card.supportedInterfaces() != null && card.supportedInterfaces().stream()
                .map(AgentInterface::protocolVersion)
                .anyMatch(version -> version != null && version.startsWith(expected));
    }

    private static String declaredVersion(AgentCard card) {
        if (card.supportedInterfaces() == null || card.supportedInterfaces().isEmpty()) {
            return "未声明";
        }
        return card.supportedInterfaces().getFirst().protocolVersion();
    }

    private static void handleEvent(ClientEvent event, StringBuilder answer, Consumer<RemoteChunk> progress,
            AtomicBoolean completed, AtomicReference<String> failure, CountDownLatch done) {
        if (event instanceof TaskUpdateEvent update) {
            if (update.getUpdateEvent() instanceof TaskArtifactUpdateEvent artifactUpdate) {
                Artifact artifact = artifactUpdate.artifact();
                String channel = channelOf(artifact.metadata());
                String delta = textOf(artifact.parts());
                if (!delta.isEmpty()) {
                    if (RemoteChunk.ANSWER.equals(channel)) {
                        answer.append(delta);
                    }
                    progress.accept(new RemoteChunk(channel, delta));
                }
            } else if (update.getUpdateEvent() instanceof TaskStatusUpdateEvent status) {
                TaskState state = status.status().state();
                if (state == TaskState.TASK_STATE_FAILED || state == TaskState.TASK_STATE_CANCELED) {
                    failure.set("远端智能体任务失败");
                }
                if (status.isFinal()) {
                    completed.set(true);
                    done.countDown();
                }
            }
            return;
        }
        if (event instanceof TaskEvent taskEvent) {
            Task task = taskEvent.getTask();
            if (task.status().state() == TaskState.TASK_STATE_FAILED) {
                failure.set("远端智能体任务失败");
            }
            if (task.status().state().isFinal()) {
                completed.set(true);
                done.countDown();
            }
            return;
        }
        if (event instanceof MessageEvent messageEvent) {
            Message message = messageEvent.getMessage();
            String delta = textOf(message.parts());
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
                    text.append(textPart.text());
                }
            }
        }
        return text.toString();
    }

    private static void await(CountDownLatch done, String baseUrl) {
        try {
            if (!done.await(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                log.warn("A2A 1.0 远端响应超时 baseUrl={}", baseUrl);
                throw new RemoteAgentException("远端智能体响应超时");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new RemoteAgentException("远端智能体调用被中断");
        }
    }
}
