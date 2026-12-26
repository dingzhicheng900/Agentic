package com.dzc.mastercontrol.graph;

import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.agent.AgentLifecycleHook;
import org.springframework.ai.agent.AttributeKey;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.stereotype.Component;

@Component
class GraphLog implements AgentLifecycleHook {

    private static final Logger log = LoggerFactory.getLogger(GraphLog.class);
    private static final AttributeKey<Long> START = AttributeKey.of("startNanos", Long.class);

    @Override
    public void onAgentStart(ExecutionContext context) {
        context.setAttribute(START, System.nanoTime());
        Object input = context.getInputValue();
        log.info("{} 开始 input={}", label(context), input == null ? "从检查点恢复" : input);
    }

    @Override
    public void onAgentCompletion(Object output, ExecutionContext context) {
        log.info("{} 完成 output={} 耗时={}ms", label(context), output, elapsed(context));
    }

    @Override
    public void onAgentInterruption(InteractionRequiredException interruption, ExecutionContext context) {
        log.info("{} 暂停于 {} 耗时={}ms", label(context), interruption.getPath(), elapsed(context));
    }

    @Override
    public void onAgentFailure(RuntimeException error, ExecutionContext context) {
        log.error("{} 失败 耗时={}ms 错误={}", label(context), elapsed(context), error.toString());
    }

    private static String label(ExecutionContext context) {
        // Java 21 的并行任务可能使用未命名虚拟线程，额外打印线程 ID。
        String[] path = context.getPath().split("/");
        String node = context.getParent() == null ? "Graph" : "Agent " + path[path.length - 1];
        return "runId=%s thread=%d %s".formatted(context.getRunId().runId(), Thread.currentThread().threadId(), node);
    }

    private static long elapsed(ExecutionContext context) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - context.requireAttribute(START));
    }
}
