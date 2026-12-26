package com.dzc.mastercontrol.a2a;

/** 远端 Agent 推来的一块增量，{@code channel} 取 reasoning 或 answer。 */
public record RemoteChunk(String channel, String delta) {

    public static final String REASONING = "reasoning";
    public static final String ANSWER = "answer";

    public RemoteChunk {
        if (channel == null || channel.isBlank()) {
            channel = ANSWER;
        }
        if (delta == null) {
            delta = "";
        }
    }
}
