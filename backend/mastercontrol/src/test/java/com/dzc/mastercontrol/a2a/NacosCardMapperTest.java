package com.dzc.mastercontrol.a2a;

import com.alibaba.nacos.api.ai.model.a2a.AgentCardDetailInfo;
import com.alibaba.nacos.api.ai.model.a2a.AgentInterface;
import com.alibaba.nacos.api.ai.model.a2a.AgentSkill;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** 验证 Nacos 卡片到总控发现模型的协议归一、接口过滤与 base URL 还原。 */
class NacosCardMapperTest {

    @Test
    void mapsSupportedInterfacesCard() {
        AgentCardDetailInfo card = card("order-agent");
        card.setSupportedInterfaces(List.of(agentInterface("JSONRPC", "http://127.0.0.1:18101/a2a", "1.0")));
        card.setSkills(List.of(skill("查询订单", "按订单号查询")));

        DiscoveredAgent agent = NacosCardMapper.map(card).orElseThrow();

        assertThat(agent.name()).isEqualTo("order-agent");
        assertThat(agent.description()).isEqualTo("订单智能体");
        assertThat(agent.interfaces()).containsExactly(
                new DiscoveredInterface("1.0", "http://127.0.0.1:18101/a2a", "http://127.0.0.1:18101"));
        assertThat(agent.skills()).containsExactly(new DiscoveredSkill("查询订单", "按订单号查询"));
        assertThat(agent.rosterLine()).contains("order-agent", "查询订单");
    }

    @Test
    void mapsLegacyCardFieldsAndNormalizesProtocol() {
        AgentCardDetailInfo card = card("express-agent");
        card.setUrl("http://127.0.0.1:18111/a2a");
        card.setPreferredTransport("JSONRPC");
        card.setProtocolVersion("0.3.0");

        DiscoveredAgent agent = NacosCardMapper.map(card).orElseThrow();

        assertThat(agent.interfaces()).containsExactly(
                new DiscoveredInterface("0.3", "http://127.0.0.1:18111/a2a", "http://127.0.0.1:18111"));
    }

    @Test
    void keepsPathPrefixWhenStrippingA2aEndpoint() {
        AgentCardDetailInfo card = card("prefix-agent");
        card.setSupportedInterfaces(List.of(
                agentInterface("JSONRPC", "http://127.0.0.1:18121/prefix/a2a", "0.2.5")));

        DiscoveredAgent agent = NacosCardMapper.map(card).orElseThrow();

        assertThat(agent.interfaces()).containsExactly(
                new DiscoveredInterface("0.2.5", "http://127.0.0.1:18121/prefix/a2a",
                        "http://127.0.0.1:18121/prefix"));
    }

    @Test
    void skipsUnsupportedProtocolAndNonJsonRpcInterface() {
        AgentCardDetailInfo card = card("unsupported-agent");
        card.setSupportedInterfaces(List.of(
                agentInterface("GRPC", "http://127.0.0.1:18131/a2a", "1.0"),
                agentInterface("JSONRPC", "http://127.0.0.1:18131/a2a", "2.0")));

        Optional<DiscoveredAgent> agent = NacosCardMapper.map(card);

        assertThat(agent).isEmpty();
    }

    @Test
    void normalizesKnownProtocolVersions() {
        assertThat(NacosCardMapper.normalizeProtocol("0.2.5")).isEqualTo("0.2.5");
        assertThat(NacosCardMapper.normalizeProtocol("0.3.0")).isEqualTo("0.3");
        assertThat(NacosCardMapper.normalizeProtocol("1.0.0")).isEqualTo("1.0");
        assertThat(NacosCardMapper.normalizeProtocol("2.0")).isNull();
    }

    private static AgentCardDetailInfo card(String name) {
        AgentCardDetailInfo card = new AgentCardDetailInfo();
        card.setName(name);
        card.setDescription("订单智能体");
        card.setVersion("1.0.0");
        return card;
    }

    private static AgentInterface agentInterface(String binding, String url, String version) {
        AgentInterface agentInterface = new AgentInterface();
        agentInterface.setProtocolBinding(binding);
        agentInterface.setUrl(url);
        agentInterface.setProtocolVersion(version);
        return agentInterface;
    }

    private static AgentSkill skill(String name, String description) {
        AgentSkill skill = new AgentSkill();
        skill.setId("s1");
        skill.setName(name);
        skill.setDescription(description);
        return skill;
    }
}
