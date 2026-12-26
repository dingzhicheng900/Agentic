package com.dzc.mastercontrol.agent;

import java.util.Map;

import com.dzc.mastercontrol.model.OrderDetails;
import com.dzc.mastercontrol.model.OrderSummary;
import org.springframework.ai.agent.AbstractAgent;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

@Component
public class AgentF extends AbstractAgent<OrderDetails, OrderSummary> {

    public AgentF() {
        super("F", "汇总订单", ParameterizedTypeReference.forType(OrderDetails.class),
                ParameterizedTypeReference.forType(OrderSummary.class), Map.of(), ExecutionPipeline.builder().build());
    }

    @Override
    protected OrderSummary execute(OrderDetails details, ExecutionContext context) {
        String purchase = "你在%s买了%s".formatted(details.shop(), details.product());
        return new OrderSummary(purchase, details.eta());
    }
}
