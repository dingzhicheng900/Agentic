package com.dzc.mastercontrol.agent;

import com.dzc.mastercontrol.a2a.A2aProgressContext;
import com.dzc.mastercontrol.a2a.RemoteAgentException;
import com.dzc.mastercontrol.a2a.RemoteAgentRegistry;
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

    // 只有这个方法对模型可见。三个远端相互独立，工具不负责规划调用顺序。
    @Tool(name = "a2a_delegate", description = "委派一次只读查询给远端智能体，返回对应智能体的结果。")
    public String delegate(
            @ToolParam(description = "目标登记名，限 order、express、meeting-room") String agent,
            @ToolParam(description = "order 传订单号，express 传运单号，meeting-room 传参会人数。只传对应的值。") String task) {
        if (agent == null || task == null || task.isBlank()) {
            return "缺少智能体名称或查询参数，请补充信息。";
        }
        String normalizedAgent = agent.strip();
        ExecutionContext context = A2aProgressContext.current();
        try {
            return remoteAgents.ask(normalizedAgent, task.strip(),
                    chunk -> A2aProgressContext.publish(context, normalizedAgent, chunk.channel(), chunk.delta()));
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
