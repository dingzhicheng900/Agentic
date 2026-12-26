package com.dzc.mastercontrol.config;

import com.dzc.mastercontrol.agent.A2aDelegateTool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.agent.graph.GraphWalker;
import org.springframework.ai.agent.graph.ModelGraphAgent;
import org.springframework.ai.agent.graph.builtins.ToolCallLoop;
import org.springframework.ai.agent.tools.ToolCallInterceptor;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OrchestratorConfig {

    private static final Logger log = LoggerFactory.getLogger(OrchestratorConfig.class);
    private static final int MAX_TOOL_ROUNDS = 8;
    private static final String INSTRUCTIONS = """
            你是中央总控，负责按需委派查询。使用中文回答，说明数据来自模拟服务。
            每次只委派一个明确任务，看到结果后再决定下一步。不要把其他任务的信息发给下游。
            只有订单号时，先查订单，从结果中原样提取运单号再查物流。
            用户已给运单号时可以直接查物流。只问订单时不必查物流。
            信息不足或未查到时，禁止猜测编号或重复相同调用。先完成其他独立查询，再说明缺少的信息。
            只能查询，不能预订或修改。汇总已获得的结果，禁止编造执行结果。
            """;

    @Bean
    ModelGraphAgent<String, String> orchestrator(ChatModel model, A2aDelegateTool delegate) {
        // 首次调用模型占一个节点，之后每轮各执行一次工具节点和模型节点。
        return ModelGraphAgent.builder(ToolCallLoop.create(), model)
                .instructions(INSTRUCTIONS)
                .tools(delegate)
                .attribute(GraphWalker.MAX_ITERATIONS, context -> 1 + 2 * MAX_TOOL_ROUNDS)
                .interceptor(logToolCalls())
                .build();
    }

    private static ToolCallInterceptor logToolCalls() {
        return (next, name, arguments, context) -> {
            String result = next.proceed(name, arguments, context);
            log.info("runId={} {} input={} output={}", context.getRunId().runId(), name, arguments, result);
            return result;
        };
    }
}
