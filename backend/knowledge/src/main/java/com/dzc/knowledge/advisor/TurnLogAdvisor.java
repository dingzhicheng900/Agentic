package com.dzc.knowledge.advisor;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class TurnLogAdvisor implements CallAdvisor {
    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        long start = System.nanoTime();
        try {
            return chain.nextCall(request);
        } finally {
            log.info("agent elapsedMs={}", (System.nanoTime() - start) / 1_000_000);
        }
    }

    @Override
    public int getOrder() {
        return 0;
    }

    @Override
    public String getName() {
        return "turnLog";
    }
}
