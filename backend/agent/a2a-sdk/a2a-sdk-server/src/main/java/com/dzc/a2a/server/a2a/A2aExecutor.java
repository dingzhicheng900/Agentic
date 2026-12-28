package com.dzc.a2a.server.a2a;

import com.dzc.a2a.core.AgentChunk;
import com.dzc.a2a.core.AgentException;
import com.dzc.a2a.core.AgentStreamHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.server.agentexecution.RequestContext;
import org.a2aproject.sdk.server.tasks.AgentEmitter;
import org.a2aproject.sdk.spec.A2AError;
import org.a2aproject.sdk.spec.TextPart;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A2A 1.0 执行器：把请求交给业务层，阻塞只产出正文，流式按通道产出增量 artifact。 */
@Slf4j
@RequiredArgsConstructor
public class A2aExecutor implements AgentExecutor {

    private final AgentStreamHandler streamHandler;

    @Override
    public void execute(RequestContext context, AgentEmitter emitter) throws A2AError {
        long startedAt = System.nanoTime();
        String taskId = context.getTaskId();
        String query = context.getUserInput("\n");
        boolean streaming = isStreaming(context);
        log.info("收到 A2A 1.0 执行请求 taskId={} streaming={} 用户输入=\"{}\"", taskId, streaming, query);
        if (!StringUtils.hasText(query)) {
            emitter.fail(new A2AError(-32602, "查询内容为空", null));
            return;
        }
        emitter.startWork();
        if (streaming) {
            streamAnswer(taskId, emitter, query, startedAt);
        } else {
            blockingAnswer(taskId, emitter, query, startedAt);
        }
    }

    @Override
    public void cancel(RequestContext context, AgentEmitter emitter) throws A2AError {
        log.info("收到 A2A 1.0 取消请求 taskId={}", context.getTaskId());
        emitter.cancel();
    }

    /** Controller 在调用流式方法时把标记放进 ServerCallContext.state，两条路径共用同一个执行器。 */
    private static boolean isStreaming(RequestContext context) {
        return context.getCallContext() != null
                && Boolean.TRUE.equals(context.getCallContext().getState().get(A2aJsonRpcSupport.STREAMING_STATE_KEY));
    }

    private void blockingAnswer(String taskId, AgentEmitter emitter, String query, long startedAt) {
        String answer;
        try {
            answer = streamHandler.answer(query);
        } catch (AgentException exception) {
            log.warn("Agent 业务失败 taskId={} message={}", taskId, exception.getMessage());
            emitter.fail(new A2AError(-32000, exception.getMessage(), null));
            return;
        } catch (RuntimeException exception) {
            log.error("Agent 阻塞执行异常 taskId={}", taskId, exception);
            emitter.fail(new A2AError(-32000, "Agent 处理失败，请稍后重试", null));
            return;
        }
        if (!StringUtils.hasText(answer)) {
            log.warn("Agent 未返回正文 taskId={}", taskId);
            emitter.fail(new A2AError(-32000, "Agent 未返回内容，请稍后重试", null));
            return;
        }
        emitter.addArtifact(List.of(new TextPart(answer)), UUID.randomUUID().toString(), null,
                Map.of("channel", AgentChunk.ANSWER), false, true);
        emitter.complete();
        log.info("任务完成 taskId={} 耗时={}ms 回答长度={}",
                taskId, (System.nanoTime() - startedAt) / 1_000_000, answer.length());
    }

    private void streamAnswer(String taskId, AgentEmitter emitter, String query, long startedAt) {
        Map<String, ArtifactState> states = new LinkedHashMap<>();
        int[] answerChunks = {0};
        try {
            streamHandler.stream(query, (AgentChunk chunk) -> {
                ArtifactState state = states.computeIfAbsent(chunk.channel(),
                        channel -> new ArtifactState(UUID.randomUUID().toString()));
                boolean append = state.chunks > 0;
                emitter.addArtifact(List.of(new TextPart(chunk.delta())), state.artifactId, null,
                        Map.of("channel", chunk.channel()), append, chunk.last());
                state.chunks++;
                if (AgentChunk.ANSWER.equals(chunk.channel())) {
                    answerChunks[0]++;
                }
            });
        } catch (AgentException exception) {
            log.warn("Agent 流式业务失败 taskId={} message={}", taskId, exception.getMessage());
            emitter.fail(new A2AError(-32000, exception.getMessage(), null));
            return;
        } catch (RuntimeException exception) {
            log.error("Agent 流式执行异常 taskId={}", taskId, exception);
            emitter.fail(new A2AError(-32000, "Agent 处理失败，请稍后重试", null));
            return;
        }
        if (answerChunks[0] == 0) {
            log.warn("Agent 流式未返回正文 taskId={}", taskId);
            emitter.fail(new A2AError(-32000, "Agent 未返回内容，请稍后重试", null));
            return;
        }
        emitter.complete();
        log.info("任务完成 taskId={} 耗时={}ms 回答分块={}",
                taskId, (System.nanoTime() - startedAt) / 1_000_000, answerChunks[0]);
    }

    /** 单个通道的流式累积态：artifactId 整通道固定，chunks=0 表示还没发过首块。 */
    private static final class ArtifactState {
        final String artifactId;
        int chunks;

        ArtifactState(String artifactId) {
            this.artifactId = artifactId;
        }
    }
}
