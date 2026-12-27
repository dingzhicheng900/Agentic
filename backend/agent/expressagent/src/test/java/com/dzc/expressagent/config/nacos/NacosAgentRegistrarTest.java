package com.dzc.expressagent.config.nacos;

import org.a2aproject.sdk.spec.AgentCapabilities;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Nacos 登记端点从卡片 supportedInterfaces 推导：协议绑定、主机、端口与路径都与卡片同源。 */
class NacosAgentRegistrarTest {

    @Test
    void resolveEndpointUsesPreferredInterfaceUrl() {
        AgentCard card = cardWithInterface("JSONRPC", "http://127.0.0.1:18083/a2a");

        NacosAgentRegistrar.Endpoint endpoint = NacosAgentRegistrar.resolveEndpoint(card);

        assertEquals(new NacosAgentRegistrar.Endpoint("JSONRPC", "127.0.0.1", 18083, "/a2a"), endpoint);
    }

    @Test
    void resolveEndpointFillsDefaultPortByScheme() {
        AgentCard httpCard = cardWithInterface("JSONRPC", "http://example.com/a2a");
        AgentCard httpsCard = cardWithInterface("JSONRPC", "https://example.com/agent/a2a");

        assertEquals(80, NacosAgentRegistrar.resolveEndpoint(httpCard).port());
        NacosAgentRegistrar.Endpoint httpsEndpoint = NacosAgentRegistrar.resolveEndpoint(httpsCard);
        assertEquals(443, httpsEndpoint.port());
        assertEquals("/agent/a2a", httpsEndpoint.path());
    }

    @Test
    void resolveEndpointFallsBackToDefaultPathWhenInterfaceUrlHasNoPath() {
        AgentCard card = cardWithInterface("JSONRPC", "http://127.0.0.1:18083");

        assertEquals("/a2a", NacosAgentRegistrar.resolveEndpoint(card).path());
    }

    @Test
    void resolveEndpointKeepsProtocolBindingFromCard() {
        AgentCard card = cardWithInterface("HTTP+JSON", "http://127.0.0.1:18083/a2a");

        assertEquals("HTTP+JSON", NacosAgentRegistrar.resolveEndpoint(card).protocolBinding());
    }

    private static AgentCard cardWithInterface(String protocolBinding, String url) {
        return AgentCard.builder()
                .name("express-agent")
                .description("测试卡片")
                .version("1.0.0")
                .capabilities(AgentCapabilities.builder().build())
                .defaultInputModes(List.of("text/plain"))
                .defaultOutputModes(List.of("text/plain"))
                .skills(List.of())
                .supportedInterfaces(List.of(new AgentInterface(protocolBinding, url, null, "1.0")))
                .build();
    }
}
