package com.dzc.mastercontrol.agent;

import java.util.Map;

import org.springframework.ai.agent.AbstractAgent;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

@Component
public class AgentD extends AbstractAgent<String, String> {

    public AgentD() {
        super("D", "查询店铺", ParameterizedTypeReference.forType(String.class),
                ParameterizedTypeReference.forType(String.class), Map.of(), ExecutionPipeline.builder().build());
    }

    @Override
    protected String execute(String shopId, ExecutionContext context) {
        return MockLookup.find(shopId, "S08", "小熊文具店", 200);
    }
}
