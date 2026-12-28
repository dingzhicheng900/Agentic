package com.dzc.a2a.nacos.registry;

import com.alibaba.nacos.api.ai.AgentService;
import com.alibaba.nacos.api.ai.AiService;
import org.a2aproject.sdk.spec.AgentCapabilities;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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

    @Test
    void constructorRejectsDuplicateNameAndVersion() {
        AgentCard card = cardWithInterface("JSONRPC", "http://127.0.0.1:18083/a2a");

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> new NacosAgentRegistrar(mock(AiService.class), List.of(card, card)));
        assertTrue(exception.getMessage().contains("express-agent@1.0.0"), exception.getMessage());
    }

    @Test
    void registerAndDeregisterEveryCard() throws Exception {
        AgentService agentService = mock(AgentService.class);
        AiService aiService = mock(AiService.class);
        when(aiService.agent()).thenReturn(agentService);
        AgentCard agentA = card("agent-a", "1.0.0", "http://127.0.0.1:18090/agents/agent-a/a2a");
        AgentCard agentB = card("agent-b", "1.0.0", "http://127.0.0.1:18090/agents/agent-b/a2a");

        NacosAgentRegistrar registrar = new NacosAgentRegistrar(aiService, List.of(agentA, agentB));
        registrar.register("demo-ns");

        verify(agentService, times(2)).releaseAgentCard(any(), eq("SERVICE"), eq(true));
        verify(agentService).registerAgentEndpoint("agent-a", "1.0.0", "127.0.0.1", 18090,
                "JSONRPC", "/agents/agent-a/a2a", false);
        verify(agentService).registerAgentEndpoint("agent-b", "1.0.0", "127.0.0.1", 18090,
                "JSONRPC", "/agents/agent-b/a2a", false);

        registrar.deregisterAndClose();

        verify(agentService).deregisterAgentEndpoint("agent-a", "1.0.0", "127.0.0.1", 18090);
        verify(agentService).deregisterAgentEndpoint("agent-b", "1.0.0", "127.0.0.1", 18090);
        verify(aiService).shutdown();
    }

    private static AgentCard cardWithInterface(String protocolBinding, String url) {
        return card("express-agent", "1.0.0", protocolBinding, url);
    }

    private static AgentCard card(String name, String version, String url) {
        return card(name, version, "JSONRPC", url);
    }

    private static AgentCard card(String name, String version, String protocolBinding, String url) {
        return AgentCard.builder()
                .name(name)
                .description("测试卡片")
                .version(version)
                .capabilities(AgentCapabilities.builder().build())
                .defaultInputModes(List.of("text/plain"))
                .defaultOutputModes(List.of("text/plain"))
                .skills(List.of())
                .supportedInterfaces(List.of(new AgentInterface(protocolBinding, url, null, "1.0")))
                .build();
    }
}
