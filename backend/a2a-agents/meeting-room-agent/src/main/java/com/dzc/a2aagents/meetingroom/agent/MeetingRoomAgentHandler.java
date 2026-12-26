package com.dzc.a2aagents.meetingroom.agent;

import com.dzc.a2aagents.spi.AgentChunk;
import com.dzc.a2aagents.spi.AgentException;
import com.dzc.a2aagents.spi.AgentStreamHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.messages.part.ReasoningPart;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.MessageAggregator;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** 会议室 Agent 业务实现：手写模型工具循环并按 reasoning / answer 通道分流增量。 */
@Slf4j
@Component
public class MeetingRoomAgentHandler implements AgentStreamHandler {

    private static final int MAX_TOOL_ROUNDS = 8;

    private static final String SYSTEM_PROMPT = """
            你是「会议室查询助手」，只负责按参会人数查询可用会议室。
            规则：
            1. 从用户消息中提取参会人数，先调用 queryMeetingRoom 工具查询，再根据工具结果回答。
            2. 只能依据工具结果回答，不得编造会议室名称或容量。
            3. 人数不合法时，提示用户提供 1 到 9999 之间的参会人数。
            4. 与会议室无关的问题一律回答「我只负责查询会议室信息」。
            """;

    private final ChatModel chatModel;
    private final ToolCallingManager toolCallingManager;
    private final ToolCallingChatOptions options;

    public MeetingRoomAgentHandler(ChatModel chatModel, ToolCallingManager toolCallingManager,
            MeetingRoomTools tools) {
        this.chatModel = chatModel;
        this.toolCallingManager = toolCallingManager;
        this.options = buildOptions(chatModel, tools);
    }

    private static ToolCallingChatOptions buildOptions(ChatModel chatModel, MeetingRoomTools tools) {
        ChatOptions base = chatModel.getOptions();
        ToolCallingChatOptions.Builder<?> builder = base instanceof ToolCallingChatOptions toolOptions
                ? toolOptions.mutate()
                : ToolCallingChatOptions.builder();
        return builder.toolCallbacks(ToolCallbacks.from(tools)).build();
    }

    @Override
    public String answer(String userInput) {
        if (!StringUtils.hasText(userInput)) {
            throw new AgentException("查询内容为空");
        }
        List<Message> messages = initialMessages(userInput);
        for (int round = 0; round < MAX_TOOL_ROUNDS; round++) {
            Prompt prompt = new Prompt(messages, options);
            ChatResponse response = chatModel.call(prompt);
            if (response == null || response.getResult() == null) {
                throw new AgentException("模型未返回内容，请稍后重试");
            }
            if (response.hasToolCalls()) {
                ToolExecutionResult result = toolCallingManager.executeToolCalls(prompt, response);
                messages = new ArrayList<>(result.conversationHistory());
                continue;
            }
            String text = response.getResult().getOutput().getText();
            if (!StringUtils.hasText(text)) {
                throw new AgentException("模型未返回内容，请稍后重试");
            }
            return text;
        }
        throw new AgentException("工具调用次数超过上限");
    }

    @Override
    public void stream(String userInput, Consumer<AgentChunk> consumer) {
        if (!StringUtils.hasText(userInput)) {
            throw new AgentException("查询内容为空");
        }
        List<Message> messages = initialMessages(userInput);
        ChannelChunkEmitter emitter = new ChannelChunkEmitter(consumer);
        for (int round = 0; round < MAX_TOOL_ROUNDS; round++) {
            Prompt prompt = new Prompt(messages, options);
            AtomicReference<ChatResponse> aggregated = new AtomicReference<>();
            AtomicBoolean toolRound = new AtomicBoolean(false);
            MessageAggregator aggregator = new MessageAggregator();
            aggregator.aggregate(chatModel.stream(prompt), aggregated::set)
                    .doOnNext(chunk -> emitChunk(chunk, toolRound, emitter))
                    .blockLast();
            ChatResponse full = aggregated.get();
            if (full == null) {
                throw new AgentException("模型未返回内容，请稍后重试");
            }
            if (full.hasToolCalls()) {
                ToolExecutionResult result = toolCallingManager.executeToolCalls(prompt, full);
                messages = new ArrayList<>(result.conversationHistory());
                continue;
            }
            emitter.finish();
            return;
        }
        throw new AgentException("工具调用次数超过上限");
    }

    private static List<Message> initialMessages(String userInput) {
        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(SYSTEM_PROMPT));
        messages.add(new UserMessage(userInput));
        return messages;
    }

    private static void emitChunk(ChatResponse chunk, AtomicBoolean toolRound, ChannelChunkEmitter emitter) {
        if (chunk == null || chunk.getResult() == null) {
            return;
        }
        AssistantMessage output = chunk.getResult().getOutput();
        if (output == null) {
            return;
        }
        if (output.hasToolCalls()) {
            toolRound.set(true);
        }
        if (output.getReasoning() != null) {
            for (ReasoningPart part : output.getReasoning()) {
                if (StringUtils.hasLength(part.text())) {
                    emitter.emit(AgentChunk.REASONING, part.text());
                }
            }
        }
        String text = output.getText();
        if (StringUtils.hasLength(text)) {
            emitter.emit(toolRound.get() ? AgentChunk.REASONING : AgentChunk.ANSWER, text);
        }
    }
}
