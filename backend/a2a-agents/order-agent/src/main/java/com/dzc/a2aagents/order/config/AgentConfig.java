package com.dzc.a2aagents.order.config;

import com.dzc.a2aagents.spi.AgentCardInfo;
import com.dzc.a2aagents.spi.ProtocolVersions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/** 订单 Agent 的卡片业务信息与协议配置校验。 */
@Configuration(proxyBeanMethods = false)
public class AgentConfig {

    public AgentConfig(@Value("${a2a.protocol}") String protocol) {
        ProtocolVersions.requireSupported(protocol);
    }

    @Bean
    public AgentCardInfo agentCardInfo() {
        return new AgentCardInfo(
                "order-agent",
                "查询订单信息的示例智能体：接收订单号查询，返回商品名称与运单号。",
                "1.0.0",
                "query_order",
                "查询订单",
                "按订单号查询商品名称与运单号。",
                List.of("order", "订单"),
                List.of("查询订单 1024", "订单 2048 买了什么？"));
    }
}
