package com.dzc.mastercontrol.agent;

import java.util.Map;

import com.dzc.mastercontrol.model.OrderSummary;
import org.springframework.ai.agent.AbstractAgent;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

@Component
public class AgentG extends AbstractAgent<OrderSummary, String> {

    public AgentG() {
        super("G", "生成答复", ParameterizedTypeReference.forType(OrderSummary.class),
                ParameterizedTypeReference.forType(String.class), Map.of(), ExecutionPipeline.builder().build());
    }

    @Override
    protected String execute(OrderSummary summary, ExecutionContext context) {
        return "%s，预计%s送达。".formatted(summary.purchase(), summary.eta());
    }
}
