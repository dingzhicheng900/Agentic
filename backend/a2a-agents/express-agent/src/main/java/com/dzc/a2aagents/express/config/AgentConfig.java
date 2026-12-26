package com.dzc.a2aagents.express.config;

import com.dzc.a2aagents.spi.AgentCardInfo;
import com.dzc.a2aagents.spi.ProtocolVersions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/** 快递 Agent 的卡片业务信息与协议配置校验。 */
@Configuration(proxyBeanMethods = false)
public class AgentConfig {

    public AgentConfig(@Value("${a2a.protocol}") String protocol) {
        ProtocolVersions.requireSupported(protocol);
    }

    @Bean
    public AgentCardInfo agentCardInfo() {
        return new AgentCardInfo(
                "express-agent",
                "查询快递物流的示例智能体：接收运单号查询，播报物流状态。",
                "1.0.0",
                "query_express",
                "查询快递物流",
                "按运单号播报当前物流状态。",
                List.of("express", "快递", "物流"),
                List.of("SF073921 到哪了？", "帮我查下运单 YT006518"));
    }
}
