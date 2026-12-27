package com.dzc.mastercontrol.agent;

import org.springframework.ai.agent.AttributeKey;
import org.springframework.ai.agent.ModelExecutionContext;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;
import org.springframework.core.ParameterizedTypeReference;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/** 模型负责决策，最后一次委派成功后直接结束，省去一次模型调用。 */
public final class DelegationGraph {

    public static final AttributeKey<Results> RESULTS = AttributeKey.of("delegationResults", Results.class);

    private DelegationGraph() {
    }

    public static Graph<String, Reply> create() {
        Node<Message, AssistantMessage> decide = AgentNodes.builder("decide")
                .inputType(Message.class)
                .outputType(AssistantMessage.class)
                .actionWithModel((message, context) -> context.call(message))
                .build();
        Node<List<ToolCall>, Round> delegate = AgentNodes.builder("delegate")
                .inputType(new ParameterizedTypeReference<List<ToolCall>>() {})
                .outputType(Round.class)
                .actionWithModel(DelegationGraph::execute)
                .build();

        return Graph.builder().inputType(String.class).outputType(Reply.class)
                .build(g -> g.transformingEdge(g.start, decide, UserMessage::new)
                        .edge(decide, delegate, AssistantMessage::hasToolCalls, AssistantMessage::getToolCalls)
                        .edge(decide, g.end, Predicate.not(AssistantMessage::hasToolCalls), Reply::fromModel)
                        .edge(delegate, g.end, Round::finished, Round::reply)
                        .edge(delegate, decide, Predicate.not(Round::finished), Round::responses));
    }

    private static Round execute(List<ToolCall> calls, ModelExecutionContext context) {
        Results results = context.requireAttribute(RESULTS);
        int previousCount = results.answers.size();
        ToolResponseMessage responses = context.executeToolCalls(calls);
        // 0.8.1 按列表顺序执行工具。等整批执行完，只采纳最后一个标记，任何失败都交回模型。
        if (results.answers.size() - previousCount != calls.size()) {
            results.hasFailure = true;
        }
        boolean finished = !results.hasFailure && results.lastTaskFinal;
        return new Round(responses, finished ? results.reply() : null);
    }

    private record Round(ToolResponseMessage responses, Reply reply) {
        boolean finished() {
            return reply != null;
        }
    }

    /** 同步接口返回完整正文，SSE 只补发尚未透传的正文。 */
    public record Reply(String answer, String streamRemainder) {
        static Reply fromModel(AssistantMessage message) {
            String text = Objects.toString(message.getText(), "");
            return new Reply(text, text);
        }
    }

    /** 每次运行独立创建。只记录成功的委派，按调用顺序保留多项查询的结果。 */
    public static final class Results {
        private final List<String> answers = new ArrayList<>();
        private final List<String> remaining = new ArrayList<>();
        private boolean lastTaskFinal;
        private boolean hasFailure;

        void add(String answer, String streamed, boolean finalTask) {
            answers.add(answer);
            String remainder = answer.startsWith(streamed) ? answer.substring(streamed.length()) : answer;
            if (!remainder.isEmpty()) {
                remaining.add(remainder);
            }
            this.lastTaskFinal = finalTask;
        }

        private Reply reply() {
            return new Reply(String.join("\n\n", answers), String.join("\n\n", remaining));
        }
    }
}
