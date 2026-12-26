package com.dzc.a2aagents.order.agent;

import com.dzc.a2aagents.spi.AgentChunk;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 按通道缓冲一块再下发：保留一块用于在流结束时标记 {@code last=true}，
 * 每个通道的 artifactId 与 append/lastChunk 语义因此稳定。
 */
final class ChannelChunkEmitter {

    private final Consumer<AgentChunk> consumer;
    private final Map<String, String> pending = new LinkedHashMap<>();

    ChannelChunkEmitter(Consumer<AgentChunk> consumer) {
        this.consumer = consumer;
    }

    void emit(String channel, String delta) {
        if (delta == null || delta.isEmpty()) {
            return;
        }
        String previous = pending.put(channel, delta);
        if (previous != null) {
            consumer.accept(new AgentChunk(channel, previous, false));
        }
    }

    void finish() {
        for (Map.Entry<String, String> entry : pending.entrySet()) {
            consumer.accept(new AgentChunk(entry.getKey(), entry.getValue(), true));
        }
        pending.clear();
    }
}
