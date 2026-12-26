package com.dzc.mastercontrol.agent;

import java.util.Map;
import java.util.regex.Pattern;

import com.dzc.mastercontrol.model.OrderKey;
import org.springframework.ai.agent.AbstractAgent;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

@Component
public class AgentA extends AbstractAgent<String, OrderKey> {

    // 演示只识别这一家商城，允许在商城名前加“请帮我查”等前缀。
    private static final Pattern ORDER = Pattern.compile("(星河商城)\\s*([0-9]+)\\s*号订单");

    public AgentA() {
        super("A", "解析商城和订单号", ParameterizedTypeReference.forType(String.class),
                ParameterizedTypeReference.forType(OrderKey.class), Map.of(), ExecutionPipeline.builder().build());
    }

    @Override
    protected OrderKey execute(String question, ExecutionContext context) {
        var match = ORDER.matcher(question);
        if (!match.find()) {
            throw new IllegalArgumentException("请提供商城和订单号，例如星河商城 1024 号订单");
        }
        return new OrderKey(match.group(1), match.group(2));
    }
}
