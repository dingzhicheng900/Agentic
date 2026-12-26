package com.dzc.a2aagents.registry;

import com.alibaba.nacos.api.ai.model.a2a.AgentCapabilities;
import com.alibaba.nacos.api.ai.model.a2a.AgentCard;
import com.alibaba.nacos.api.ai.model.a2a.AgentInterface;
import com.alibaba.nacos.api.ai.model.a2a.AgentSkill;
import com.dzc.a2aagents.spi.AgentCardInfo;
import com.dzc.a2aagents.spi.ProtocolVersions;

import java.util.List;

/**
 * 由 Agent 的业务卡片信息与当前启用的协议构造 Nacos 3 卡片。
 * 同时写旧字段（url / preferredTransport / protocolVersion）和 1.0 的 supportedInterfaces，
 * 让不同版本的 Nacos 客户端和总控都能从同一张卡片里读到协议与地址。
 */
public final class NacosAgentCardFactory {

    private static final String TRANSPORT = "JSONRPC";
    private static final String TEXT_PLAIN = "text/plain";

    private NacosAgentCardFactory() {
    }

    public static AgentCard create(AgentCardInfo info, String protocol, String publicUrl) {
        String protocolVersion = ProtocolVersions.cardProtocolVersion(protocol);
        AgentCard card = new AgentCard();
        card.setName(info.name());
        card.setDescription(info.description());
        card.setVersion(info.version());
        card.setProtocolVersion(protocolVersion);
        card.setPreferredTransport(TRANSPORT);
        card.setUrl(publicUrl);
        card.setCapabilities(capabilities());
        card.setDefaultInputModes(List.of(TEXT_PLAIN));
        card.setDefaultOutputModes(List.of(TEXT_PLAIN));
        card.setSkills(List.of(skill(info)));
        card.setSupportedInterfaces(List.of(agentInterface(publicUrl, protocolVersion)));
        return card;
    }

    private static AgentCapabilities capabilities() {
        AgentCapabilities capabilities = new AgentCapabilities();
        capabilities.setStreaming(true);
        capabilities.setPushNotifications(false);
        capabilities.setExtendedAgentCard(false);
        return capabilities;
    }

    private static AgentSkill skill(AgentCardInfo info) {
        AgentSkill skill = new AgentSkill();
        skill.setId(info.skillId());
        skill.setName(info.skillName());
        skill.setDescription(info.skillDescription());
        skill.setTags(info.tags());
        skill.setExamples(info.examples());
        return skill;
    }

    private static AgentInterface agentInterface(String publicUrl, String protocolVersion) {
        AgentInterface agentInterface = new AgentInterface();
        agentInterface.setProtocolBinding(TRANSPORT);
        agentInterface.setUrl(publicUrl);
        agentInterface.setProtocolVersion(protocolVersion);
        return agentInterface;
    }
}
