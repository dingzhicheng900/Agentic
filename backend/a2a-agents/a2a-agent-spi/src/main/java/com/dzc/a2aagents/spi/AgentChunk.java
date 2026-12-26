package com.dzc.a2aagents.spi;

/**
 * Agent 流式输出的一块增量。
 *
 * @param channel 通道名，取 {@link #REASONING} 或 {@link #ANSWER}
 * @param delta   增量文本
 * @param last    是否为该通道的最后一块
 */
public record AgentChunk(String channel, String delta, boolean last) {

    /** 思考过程通道。 */
    public static final String REASONING = "reasoning";

    /** 最终回答通道。 */
    public static final String ANSWER = "answer";

    public AgentChunk {
        if (channel == null || channel.isBlank()) {
            throw new IllegalArgumentException("channel 不能为空");
        }
        if (delta == null || delta.isEmpty()) {
            throw new IllegalArgumentException("delta 不能为空");
        }
    }
}
