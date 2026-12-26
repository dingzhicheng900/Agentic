package com.dzc.a2aagents.registry;

import com.alibaba.nacos.api.ai.model.a2a.AgentCard;
import com.alibaba.nacos.api.ai.utils.A2aAgentCardUtils;
import com.dzc.a2aagents.spi.AgentCardInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 三种协议下生成的 Nacos 卡片都满足 Nacos 3.3.1 校验器，并携带对应协议与端点。 */
class NacosAgentCardFactoryTest {

    private static final String PUBLIC_URL = "http://127.0.0.1:18101/a2a";
    private static final AgentCardInfo INFO = new AgentCardInfo(
            "order-agent", "订单智能体", "1.0.0", "query_order", "查询订单", "按订单号查询",
            List.of("order"), List.of("查询订单 1024"));

    @ParameterizedTest
    @CsvSource({"0.2.5,0.2.5", "0.3,0.3.0", "1.0,1.0"})
    void buildsValidCardForEachProtocol(String protocol, String expectedVersion) throws Exception {
        AgentCard card = NacosAgentCardFactory.create(INFO, protocol, PUBLIC_URL);

        assertEquals("order-agent", card.getName());
        assertEquals(expectedVersion, card.getProtocolVersion());
        assertEquals("JSONRPC", card.getPreferredTransport());
        assertEquals(PUBLIC_URL, card.getUrl());
        assertEquals(1, card.getSupportedInterfaces().size());
        assertEquals(expectedVersion, card.getSupportedInterfaces().getFirst().getProtocolVersion());
        assertEquals(PUBLIC_URL, card.getSupportedInterfaces().getFirst().getUrl());
        assertEquals("JSONRPC", card.getSupportedInterfaces().getFirst().getProtocolBinding());
        assertNotNull(card.getCapabilities());
        assertTrue(card.getCapabilities().getStreaming());
        assertEquals(1, card.getSkills().size());

        A2aAgentCardUtils.validateAgentCard(card);
    }

    @Test
    void rejectsUnsupportedProtocol() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> NacosAgentCardFactory.create(INFO, "2.0", PUBLIC_URL));
    }
}
