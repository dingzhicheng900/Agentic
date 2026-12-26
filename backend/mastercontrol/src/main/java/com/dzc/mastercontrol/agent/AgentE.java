package com.dzc.mastercontrol.agent;

import java.util.Map;

import org.springframework.ai.agent.AbstractAgent;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

@Component
public class AgentE extends AbstractAgent<String, String> {

    public AgentE() {
        super("E", "查询预计到货时间", ParameterizedTypeReference.forType(String.class),
                ParameterizedTypeReference.forType(String.class), Map.of(), ExecutionPipeline.builder().build());
    }

    @Override
    protected String execute(String trackingNo, ExecutionContext context) {
        return MockLookup.find(trackingNo, "T77", "明天下午", 100);
    }
}
