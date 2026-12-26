package com.dzc.mastercontrol.agent;

import java.util.Map;

import org.springframework.ai.agent.AbstractAgent;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

@Component
public class AgentC extends AbstractAgent<String, String> {

    public AgentC() {
        super("C", "查询商品", ParameterizedTypeReference.forType(String.class),
                ParameterizedTypeReference.forType(String.class), Map.of(), ExecutionPipeline.builder().build());
    }

    @Override
    protected String execute(String productId, ExecutionContext context) {
        return MockLookup.find(productId, "P42", "蓝色书包", 300);
    }
}
