package com.dzc.expressagent.a2a;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.server.agentexecution.RequestContext;
import org.a2aproject.sdk.server.tasks.AgentEmitter;
import org.a2aproject.sdk.spec.A2AError;
import org.a2aproject.sdk.spec.TextPart;
import org.jspecify.annotations.NonNull;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.part.ReasoningPart;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 把 A2A 请求交给 Spring AI 快递小助：阻塞请求返回单段回答，流式请求按模型增量输出 artifact。 */
@Component
@Slf4j
@RequiredArgsConstructor
public class ExpressAgentExecutor implements AgentExecutor {

    /** artifact.metadata.channel 取值：模型推理过程，与 agent/a2a 网关的 REASONING 通道约定一致。 */
    private static final String REASONING_CHANNEL = "reasoning";

    /** artifact.metadata.channel 取值：最终回答正文。 */
    private static final String ANSWER_CHANNEL = "answer";

    /** LLM 调用跑在 DefaultRequestHandler 配置的执行器线程（虚拟线程池）上。 */
    private final ChatClient chatClient;

    @Override
    public void execute(RequestContext context, @NonNull AgentEmitter emitter) throws A2AError {
        long startedAt = System.nanoTime();
        String taskId = context.getTaskId();
        String contextId = context.getContextId();
        String query = context.getUserInput();
        String a2aVersion = context.getCallContext() != null
                ? context.getCallContext().getRequestedProtocolVersion()
                : null;
        boolean streaming = isStreaming(context);
        log.info("收到 A2A 执行请求 taskId={} contextId={} a2aVersion={} streaming={} 续接已有任务={} 用户输入=\"{}\"",
                taskId, contextId, a2aVersion, streaming, context.getTask() != null, query);
        if (!StringUtils.hasText(query)) {
            log.warn("查询内容为空，任务失败 taskId={} contextId={}", taskId, contextId);
            emitter.fail(new A2AError(-32602, "查询内容为空", null));
            return;
        }
        emitter.startWork();
        log.info("任务进入处理中 taskId={} 状态=WORKING", taskId);
        if (streaming) {
            streamAnswer(context, emitter, query, startedAt);
        } else {
            blockingAnswer(context, emitter, query, startedAt);
        }
    }

    /** Controller 在调用流式方法时把标记放进 ServerCallContext.state，两条路径共用同一个执行器。 */
    private static boolean isStreaming(RequestContext context) {
        return context.getCallContext() != null
                && Boolean.TRUE.equals(context.getCallContext().getState().get(A2aJsonRpcSupport.STREAMING_STATE_KEY));
    }

    /** 阻塞路径保持原行为：等模型完整回答后产出单段 artifact，再标记任务完成。 */
    private void blockingAnswer(RequestContext context, AgentEmitter emitter, String query, long startedAt) {
        String taskId = context.getTaskId();
        String contextId = context.getContextId();
        String answer;
        long modelStartedAt = System.nanoTime();
        try {
            answer = chatClient.prompt().user(query).call().content();
        } catch (RuntimeException exception) {
            log.error("快递小助处理失败 taskId={} contextId={} query={}", taskId, contextId, query, exception);
            emitter.fail(new A2AError(-32000, "快递小助处理失败，请稍后重试", null));
            return;
        }
        log.info("模型调用完成 taskId={} 耗时={}ms 回答=\"{}\"",
                taskId, (System.nanoTime() - modelStartedAt) / 1_000_000, answer);
        if (answer == null) {
            log.warn("模型未返回内容，任务失败 taskId={} contextId={}", taskId, contextId);
            emitter.fail(new A2AError(-32000, "快递小助未返回内容，请稍后重试", null));
            return;
        }
        emitter.addArtifact(List.of(new TextPart(answer)));
        log.info("任务产出 artifact taskId={} 文本长度={}", taskId, answer.length());
        emitter.complete();
        log.info("任务完成 taskId={} 总耗时={}ms", taskId, (System.nanoTime() - startedAt) / 1_000_000);
    }

    /**
     * 流式路径按模型增量产出 artifact：ReasoningPart 走 reasoning 通道，TextPart 走 answer 通道，
     * 两个通道各自固定 artifactId；首块 append=false 建 artifact，后续块 append=true 追加。
     */
    private void streamAnswer(RequestContext context, AgentEmitter emitter, String query, long startedAt) {
        String taskId = context.getTaskId();
        String contextId = context.getContextId();
        StreamArtifact reasoning = new StreamArtifact();
        StreamArtifact answer = new StreamArtifact();
        long modelStartedAt = System.nanoTime();
        try {
            for (ChatResponse response : chatClient.prompt().user(query).stream().chatResponse().toIterable()) {
                if (response == null || response.getResult() == null) {
                    continue;
                }
                AssistantMessage output = response.getResult().getOutput();
                if (output == null) {
                    continue;
                }
                for (ReasoningPart part : output.getReasoning()) {
                    if (StringUtils.hasLength(part.text())) {
                        emitChunk(emitter, reasoning, REASONING_CHANNEL, part.text(), taskId, modelStartedAt);
                    }
                }
                String text = output.getText();
                if (StringUtils.hasLength(text)) {
                    emitChunk(emitter, answer, ANSWER_CHANNEL, text, taskId, modelStartedAt);
                }
            }
        } catch (RuntimeException exception) {
            log.error("快递小助流式处理失败 taskId={} contextId={} query={} 已输出思考分块={} 回答分块={}",
                    taskId, contextId, query, reasoning.chunks, answer.chunks, exception);
            emitter.fail(new A2AError(-32000, "快递小助处理失败，请稍后重试", null));
            return;
        }
        long modelElapsedMs = (System.nanoTime() - modelStartedAt) / 1_000_000;
        if (answer.chunks == 0) {
            log.warn("模型未返回正文，任务失败 taskId={} contextId={} 思考分块={} 耗时={}ms",
                    taskId, contextId, reasoning.chunks, modelElapsedMs);
            emitter.fail(new A2AError(-32000, "快递小助未返回内容，请稍后重试", null));
            return;
        }
        log.info("模型流式调用完成 taskId={} 耗时={}ms 思考分块={} 思考长度={} 回答分块={} 回答长度={} 回答=\"{}\"",
                taskId, modelElapsedMs, reasoning.chunks, reasoning.text.length(),
                answer.chunks, answer.text.length(), answer.text);
        emitter.complete();
        log.info("任务完成 taskId={} 总耗时={}ms", taskId, (System.nanoTime() - startedAt) / 1_000_000);
    }

    /** 往固定通道 artifact 追加一块增量；metadata.channel 供 A2A 调用方区分思考与正文。 */
    private void emitChunk(AgentEmitter emitter, StreamArtifact artifact, String channel, String delta,
            String taskId, long modelStartedAt) {
        boolean append = artifact.chunks > 0;
        emitter.addArtifact(List.of(new TextPart(delta)), artifact.artifactId, null,
                Map.of("channel", channel), append, null);
        artifact.text.append(delta);
        artifact.chunks++;
        if (!append) {
            log.info("首个{}分块到达 taskId={} 耗时={}ms 首块=\"{}\"",
                    channel, taskId, (System.nanoTime() - modelStartedAt) / 1_000_000, delta);
        }
    }

    /** 单个通道的流式累积态：artifactId 整通道固定，chunks=0 表示还没发过首块。 */
    private static final class StreamArtifact {
        final String artifactId = UUID.randomUUID().toString();
        final StringBuilder text = new StringBuilder();
        int chunks;
    }
}
