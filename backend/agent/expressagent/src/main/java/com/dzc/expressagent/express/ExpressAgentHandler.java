package com.dzc.expressagent.express;

import com.dzc.a2a.core.AgentChunk;
import com.dzc.a2a.core.AgentException;
import com.dzc.a2a.core.AgentStreamHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.part.ReasoningPart;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/** 快递小助业务实现：把 A2A 请求交给 Spring AI ChatClient，按 reasoning / answer 通道输出增量。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExpressAgentHandler implements AgentStreamHandler {

    private final ChatClient chatClient;

    @Override
    public String answer(String userInput) {
        if (!StringUtils.hasText(userInput)) {
            throw new AgentException("查询内容为空");
        }
        long startedAt = System.nanoTime();
        String answer;
        try {
            answer = chatClient.prompt().user(userInput).call().content();
        } catch (RuntimeException exception) {
            log.error("快递小助处理失败 query={}", userInput, exception);
            throw new AgentException("快递小助处理失败，请稍后重试", exception);
        }
        log.info("模型调用完成 耗时={}ms 回答=\"{}\"", (System.nanoTime() - startedAt) / 1_000_000, answer);
        if (!StringUtils.hasText(answer)) {
            throw new AgentException("快递小助未返回内容，请稍后重试");
        }
        return answer;
    }

    @Override
    public void stream(String userInput, Consumer<AgentChunk> consumer) {
        if (!StringUtils.hasText(userInput)) {
            throw new AgentException("查询内容为空");
        }
        long startedAt = System.nanoTime();
        ChannelChunkEmitter emitter = new ChannelChunkEmitter(consumer);
        boolean[] answerSeen = {false};
        try {
            for (ChatResponse response : chatClient.prompt().user(userInput).stream().chatResponse().toIterable()) {
                if (response == null || response.getResult() == null) {
                    continue;
                }
                AssistantMessage output = response.getResult().getOutput();
                if (output == null) {
                    continue;
                }
                for (ReasoningPart part : output.getReasoning()) {
                    if (StringUtils.hasLength(part.text())) {
                        emitter.emit(AgentChunk.REASONING, part.text());
                    }
                }
                String text = output.getText();
                if (StringUtils.hasLength(text)) {
                    answerSeen[0] = true;
                    emitter.emit(AgentChunk.ANSWER, text);
                }
            }
        } catch (RuntimeException exception) {
            log.error("快递小助流式处理失败 query={}", userInput, exception);
            throw new AgentException("快递小助处理失败，请稍后重试", exception);
        }
        if (!answerSeen[0]) {
            throw new AgentException("快递小助未返回内容，请稍后重试");
        }
        emitter.finish();
        log.info("模型流式调用完成 耗时={}ms", (System.nanoTime() - startedAt) / 1_000_000);
    }

    /** 按通道缓冲一块再下发：保留一块用于在流结束时标记 {@code last=true}。 */
    private static final class ChannelChunkEmitter {

        private final Consumer<AgentChunk> consumer;
        private final Map<String, String> pending = new LinkedHashMap<>();

        ChannelChunkEmitter(Consumer<AgentChunk> consumer) {
            this.consumer = consumer;
        }

        void emit(String channel, String delta) {
            if (delta == null || delta.isEmpty()) {
                return;
            }
            String previous = pending.put(channel, delta);
            if (previous != null) {
                consumer.accept(new AgentChunk(channel, previous, false));
            }
        }

        void finish() {
            for (Map.Entry<String, String> entry : pending.entrySet()) {
                consumer.accept(new AgentChunk(entry.getKey(), entry.getValue(), true));
            }
            pending.clear();
        }
    }
}
