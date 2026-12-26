package com.dzc.mastercontrol.agent;

import java.util.Map;

import com.dzc.mastercontrol.model.OrderIds;
import com.dzc.mastercontrol.model.OrderKey;
import org.springframework.ai.agent.AbstractAgent;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

@Component
public class AgentB extends AbstractAgent<OrderKey, OrderIds> {

    public AgentB() {
        super("B", "查询订单编号", ParameterizedTypeReference.forType(OrderKey.class),
                ParameterizedTypeReference.forType(OrderIds.class), Map.of(), ExecutionPipeline.builder().build());
    }

    @Override
    protected OrderIds execute(OrderKey key, ExecutionContext context) {
        if (!"星河商城".equals(key.mall()) || !"1024".equals(key.orderNo())) {
            throw new IllegalArgumentException("演示数据只包含星河商城 1024 号订单");
        }
        return new OrderIds("P42", "S08", "T77");
    }
}
