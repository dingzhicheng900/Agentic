package com.dzc.a2aagents.protocol025;

import com.dzc.a2aagents.spi.AgentChunk;
import com.dzc.a2aagents.spi.AgentException;
import com.dzc.a2aagents.spi.AgentStreamHandler;
import io.a2a.server.agentexecution.AgentExecutor;
import io.a2a.server.agentexecution.RequestContext;
import io.a2a.server.events.EventQueue;
import io.a2a.server.tasks.TaskUpdater;
import io.a2a.spec.Artifact;
import io.a2a.spec.JSONRPCError;
import io.a2a.spec.Message;
import io.a2a.spec.TaskArtifactUpdateEvent;
import io.a2a.spec.TextPart;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A2A 0.2.5 执行器：用 TaskUpdater 推进任务状态，直接构造 TaskArtifactUpdateEvent 携带 append/lastChunk。 */
@Slf4j
@RequiredArgsConstructor
public class A2a025Executor implements AgentExecutor {

    /** 与其它协议基座共用的流式状态键，Controller 写入 params.metadata。 */
    static final String STREAMING_STATE_KEY = "a2aagents.streaming";

    private final AgentStreamHandler streamHandler;

    @Override
    public void execute(RequestContext context, EventQueue eventQueue) throws JSONRPCError {
        long startedAt = System.nanoTime();
        String taskId = context.getTaskId();
        String query = context.getUserInput("\n");
        boolean streaming = isStreaming(context);
        log.info("收到 A2A 0.2.5 执行请求 taskId={} streaming={} 用户输入=\"{}\"", taskId, streaming, query);
        TaskUpdater updater = new TaskUpdater(context, eventQueue);
        if (!StringUtils.hasText(query)) {
            updater.fail(errorMessage(context, "查询内容为空"));
            return;
        }
        updater.startWork();
        if (streaming) {
            streamAnswer(context, eventQueue, updater, query, startedAt);
        } else {
            blockingAnswer(context, eventQueue, updater, query, startedAt);
        }
    }

    @Override
    public void cancel(RequestContext context, EventQueue eventQueue) throws JSONRPCError {
        log.info("收到 A2A 0.2.5 取消请求 taskId={}", context.getTaskId());
        new TaskUpdater(context, eventQueue).cancel();
    }

    private static boolean isStreaming(RequestContext context) {
        if (context.getParams() == null || context.getParams().metadata() == null) {
            return false;
        }
        return Boolean.TRUE.equals(context.getParams().metadata().get(STREAMING_STATE_KEY));
    }

    private void blockingAnswer(RequestContext context, EventQueue eventQueue, TaskUpdater updater,
            String query, long startedAt) {
        String taskId = context.getTaskId();
        String answer;
        try {
            answer = streamHandler.answer(query);
        } catch (AgentException exception) {
            log.warn("Agent 业务失败 taskId={} message={}", taskId, exception.getMessage());
            updater.fail(errorMessage(context, exception.getMessage()));
            return;
        } catch (RuntimeException exception) {
            log.error("Agent 阻塞执行异常 taskId={}", taskId, exception);
            updater.fail(errorMessage(context, "Agent 处理失败，请稍后重试"));
            return;
        }
        if (!StringUtils.hasText(answer)) {
            log.warn("Agent 未返回正文 taskId={}", taskId);
            updater.fail(errorMessage(context, "Agent 未返回内容，请稍后重试"));
            return;
        }
        String artifactId = UUID.randomUUID().toString();
        enqueueArtifact(context, eventQueue, artifactId, "answer", answer, false, true);
        updater.complete();
        log.info("任务完成 taskId={} 耗时={}ms 回答长度={}",
                taskId, (System.nanoTime() - startedAt) / 1_000_000, answer.length());
    }

    private void streamAnswer(RequestContext context, EventQueue eventQueue, TaskUpdater updater,
            String query, long startedAt) {
        String taskId = context.getTaskId();
        Map<String, ArtifactState> states = new LinkedHashMap<>();
        int[] answerChunks = {0};
        try {
            streamHandler.stream(query, (AgentChunk chunk) -> {
                ArtifactState state = states.computeIfAbsent(chunk.channel(),
                        channel -> new ArtifactState(UUID.randomUUID().toString()));
                boolean append = state.chunks > 0;
                enqueueArtifact(context, eventQueue, state.artifactId, chunk.channel(), chunk.delta(),
                        append, chunk.last());
                state.chunks++;
                if (AgentChunk.ANSWER.equals(chunk.channel())) {
                    answerChunks[0]++;
                }
            });
        } catch (AgentException exception) {
            log.warn("Agent 流式业务失败 taskId={} message={}", taskId, exception.getMessage());
            updater.fail(errorMessage(context, exception.getMessage()));
            return;
        } catch (RuntimeException exception) {
            log.error("Agent 流式执行异常 taskId={}", taskId, exception);
            updater.fail(errorMessage(context, "Agent 处理失败，请稍后重试"));
            return;
        }
        if (answerChunks[0] == 0) {
            log.warn("Agent 流式未返回正文 taskId={}", taskId);
            updater.fail(errorMessage(context, "Agent 未返回内容，请稍后重试"));
            return;
        }
        updater.complete();
        log.info("任务完成 taskId={} 耗时={}ms 回答分块={}",
                taskId, (System.nanoTime() - startedAt) / 1_000_000, answerChunks[0]);
    }

    /** 直接构造 TaskArtifactUpdateEvent，补齐 0.2.5 TaskUpdater.addArtifact 缺失的 append 与 lastChunk。 */
    private static void enqueueArtifact(RequestContext context, EventQueue eventQueue, String artifactId,
            String channel, String delta, boolean append, boolean lastChunk) {
        Artifact artifact = new Artifact.Builder()
                .artifactId(artifactId)
                .parts(List.of(new TextPart(delta)))
                .metadata(Map.of("channel", channel))
                .build();
        TaskArtifactUpdateEvent event = new TaskArtifactUpdateEvent.Builder()
                .taskId(context.getTaskId())
                .contextId(context.getContextId())
                .artifact(artifact)
                .append(append)
                .lastChunk(lastChunk)
                .metadata(Map.of("channel", channel))
                .build();
        eventQueue.enqueueEvent(event);
    }

    private static Message errorMessage(RequestContext context, String text) {
        return new Message.Builder()
                .role(Message.Role.AGENT)
                .taskId(context.getTaskId())
                .contextId(context.getContextId())
                .parts(List.of(new TextPart(text)))
                .build();
    }

    private static final class ArtifactState {
        final String artifactId;
        int chunks;

        ArtifactState(String artifactId) {
            this.artifactId = artifactId;
        }
    }
}
