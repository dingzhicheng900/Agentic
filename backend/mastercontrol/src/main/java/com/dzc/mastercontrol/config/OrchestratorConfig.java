package com.dzc.mastercontrol.config;

import com.dzc.mastercontrol.a2a.RemoteAgentRegistry;
import com.dzc.mastercontrol.agent.A2aDelegateTool;
import com.dzc.mastercontrol.agent.DelegationGraph;
import com.dzc.mastercontrol.interceptor.A2aProgressContextInterceptor;
import com.dzc.mastercontrol.interceptor.ToolCallLoggingInterceptor;
import org.springframework.ai.agent.graph.GraphWalker;
import org.springframework.ai.agent.graph.ModelGraphAgent;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OrchestratorConfig {

    private static final int MAX_TOOL_ROUNDS = 8;
    private static final String INSTRUCTIONS = """
            你是中央总控，负责按需委派查询。使用中文回答。
            每个工具调用只委派一个明确任务。相互依赖的任务分轮执行，不要把其他任务的信息发给下游。
            只有订单号时，先查订单，从结果中原样提取运单号再查物流。
            用户已给运单号时可以直接查物流。只问订单时不必查物流。
            信息不足或未查到时，禁止猜测编号或重复相同调用。先完成其他独立查询，再说明缺少的信息。
            只能查询，不能预订或修改。禁止编造执行结果。
            每次委派都指定 finalTask。若本次成功即可完成所有请求，设为 true，系统直接返回各次查询原文。
            独立任务可在同轮委派，只有最后一个调用可以设为 true。若后续还需查询，整轮都设为 false。
            单独查订单、物流或会议室时设为 true。查订单的物流时，先查订单设为 false，最后查物流设为 true。
            还有其他查询、需要依赖本次结果继续决策、处理失败或用户要求综合分析时，设为 false。
            委派失败后请说明缺失的信息并保留其他查询结果。

            可用远端智能体（来自 Nacos 发现）：
            %s
            委派时 agent 参数必须使用上面列出的名称，task 只传该智能体技能需要的查询参数。
            """;

    @Bean
    ModelGraphAgent<String, DelegationGraph.Reply> orchestrator(
            ChatModel model,
            A2aDelegateTool delegate,
            RemoteAgentRegistry remoteAgents,
            ToolCallLoggingInterceptor loggingInterceptor,
            A2aProgressContextInterceptor progressInterceptor) {
        String roster = remoteAgents.rosterDescription();
        if (roster == null || roster.isBlank()) {
            roster = "（当前没有发现可用远端智能体）";
        }
        // 最多八轮委派，末轮未能直接结束时仍可调用一次模型。
        return ModelGraphAgent.builder(DelegationGraph.create(), model)
                .instructions(INSTRUCTIONS.formatted(roster))
                .tools(delegate)
                .attribute(DelegationGraph.RESULTS, context -> new DelegationGraph.Results())
                .attribute(GraphWalker.MAX_ITERATIONS, context -> 1 + 2 * MAX_TOOL_ROUNDS)
                .interceptor(loggingInterceptor)
                .interceptor(progressInterceptor)
                .build();
    }
}
