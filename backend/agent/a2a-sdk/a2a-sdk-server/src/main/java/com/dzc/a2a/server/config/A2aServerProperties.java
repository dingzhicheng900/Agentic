package com.dzc.a2a.server.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * A2A 服务端配置，前缀 a2a。
 * 卡片与对外地址由业务模块提供的 A2aAgent / AgentCard Bean 决定，这里只管执行器行为。
 */
@ConfigurationProperties(prefix = "a2a")
public record A2aServerProperties(
        /* 是否要求授权；本机匿名演示默认 false（fail-open）。 */
        boolean authorizationRequired,
        /* Agent 任务完成等待秒数；LLM 工具循环可能数十秒，默认 120。 */
        int agentCompletionTimeoutSeconds,
        /* 流式事件消费完成等待秒数，默认 120。 */
        int consumptionCompletionTimeoutSeconds) {

    private static final int DEFAULT_TIMEOUT_SECONDS = 120;

    public A2aServerProperties {
        agentCompletionTimeoutSeconds = agentCompletionTimeoutSeconds <= 0
                ? DEFAULT_TIMEOUT_SECONDS
                : agentCompletionTimeoutSeconds;
        consumptionCompletionTimeoutSeconds = consumptionCompletionTimeoutSeconds <= 0
                ? DEFAULT_TIMEOUT_SECONDS
                : consumptionCompletionTimeoutSeconds;
    }
}
