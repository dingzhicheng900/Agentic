package com.dzc.mastercontrol.agent;

import com.dzc.mastercontrol.a2a.A2aProgressContext;
import com.dzc.mastercontrol.a2a.RemoteAgentException;
import com.dzc.mastercontrol.a2a.RemoteAgentRegistry;
import com.dzc.mastercontrol.a2a.RemoteChunk;
import org.springframework.ai.agent.ExecutionContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.concurrent.CancellationException;

@Slf4j
@Component
@RequiredArgsConstructor
public class A2aDelegateTool {

    private final RemoteAgentRegistry remoteAgents;

    // 只有这个方法对模型可见。远端名单来自 Nacos 卡片，工具不负责规划调用顺序。
    @Tool(name = "a2a_delegate", description = "委派一次只读查询给远端智能体，返回对应智能体的结果。可用智能体以系统提示中的 Nacos 发现名单为准。")
    public String delegate(
            @ToolParam(description = "目标智能体名称，必须是系统提示中列出的 Nacos 已发现智能体名称。") String agent,
            @ToolParam(description = "传给目标智能体的查询参数，具体含义由目标智能体的技能说明决定。") String task,
            @ToolParam(description = "本次成功即可直接返回所有查询原文时为 true，仍需查询或综合分析时为 false。")
            Boolean finalTask) {
        if (agent == null || task == null || task.isBlank()) {
            return "缺少智能体名称或查询参数，请补充信息。";
        }
        String normalizedAgent = agent.strip();
        ExecutionContext context = A2aProgressContext.current();
        try {
            StringBuilder streamed = new StringBuilder();
            String answer = remoteAgents.ask(normalizedAgent, task.strip(), chunk -> {
                A2aProgressContext.publish(context, normalizedAgent, chunk.channel(), chunk.delta());
                if (RemoteChunk.ANSWER.equals(chunk.channel())) {
                    streamed.append(chunk.delta());
                }
            });
            if (answer == null || answer.isBlank()) {
                return "远端智能体未返回正文";
            }
            context.requireAttribute(DelegationGraph.RESULTS).add(answer, streamed.toString(), Boolean.TRUE.equals(finalTask));
            return answer;
        } catch (CancellationException exception) {
            throw exception;
        } catch (RemoteAgentException exception) {
            log.warn("远端委派失败 agent={} message={}", normalizedAgent, exception.getMessage());
            return exception.getMessage();
        } catch (RuntimeException exception) {
            log.error("远端委派异常 agent={}", normalizedAgent, exception);
            return "远端智能体调用失败，请稍后重试。";
        }
    }
}
