package com.dzc.a2aagents.meetingroom;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.messages.part.ReasoningPart;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 测试替身：首轮返回 queryMeetingRoom 工具调用，附带 ReasoningPart 与工具调用前文本；
 * 第二轮基于工具结果返回最终 TextPart，不访问真实模型。
 */
final class FakeMeetingRoomModel implements ChatModel {

    private static final Pattern ATTENDEES = Pattern.compile("\\d+");

    @Override
    public ChatResponse call(Prompt prompt) {
        Message last = lastMessage(prompt);
        if (last instanceof ToolResponseMessage toolResponse) {
            return new ChatResponse(List.of(new Generation(new AssistantMessage("查询结果：" + toolResult(toolResponse)))));
        }
        String attendees = extractAttendees(prompt);
        AssistantMessage toolCall = AssistantMessage.builder()
                .content("")
                .toolCalls(List.of(new AssistantMessage.ToolCall("call-1", "function", "queryMeetingRoom",
                        "{\"attendees\":\"" + attendees + "\"}")))
                .build();
        return new ChatResponse(List.of(new Generation(toolCall)));
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        Message last = lastMessage(prompt);
        if (last instanceof ToolResponseMessage toolResponse) {
            String data = toolResult(toolResponse);
            return Flux.just(
                    chunk(AssistantMessage.builder().content("查询结果：").build()),
                    chunk(AssistantMessage.builder().content(data).build()));
        }
        String attendees = extractAttendees(prompt);
        AssistantMessage toolRound = AssistantMessage.builder()
                .content("我来查一下会议室。")
                .reasoning(ReasoningPart.of("先调用会议室查询工具"))
                .toolCalls(List.of(new AssistantMessage.ToolCall("call-1", "function", "queryMeetingRoom",
                        "{\"attendees\":\"" + attendees + "\"}")))
                .build();
        return Flux.just(chunk(toolRound));
    }

    private static ChatResponse chunk(AssistantMessage message) {
        return new ChatResponse(List.of(new Generation(message)));
    }

    private static Message lastMessage(Prompt prompt) {
        List<Message> instructions = prompt.getInstructions();
        return instructions.get(instructions.size() - 1);
    }

    private static String toolResult(ToolResponseMessage toolResponse) {
        return toolResponse.getResponses().isEmpty()
                ? ""
                : toolResponse.getResponses().getFirst().responseData();
    }

    private static String extractAttendees(Prompt prompt) {
        String userText = prompt.getInstructions().stream()
                .filter(UserMessage.class::isInstance)
                .map(message -> ((UserMessage) message).getText())
                .findFirst()
                .orElse("");
        Matcher matcher = ATTENDEES.matcher(userText);
        return matcher.find() ? matcher.group() : "";
    }
}
