package com.dzc.expressagent.config.nacos;

import com.alibaba.nacos.api.ai.model.a2a.AgentCard;
import com.alibaba.nacos.api.utils.json.JsonUtils;
import org.a2aproject.sdk.jsonrpc.common.json.JsonProcessingException;
import org.a2aproject.sdk.jsonrpc.common.json.JsonUtil;

/** 协议卡片到 Nacos 模型卡片的转换工具，无实例状态。 */
public final class NacosAgentCardConverter {

    private NacosAgentCardConverter() {
    }

    /**
     * 由协议卡片机械转换的 Nacos 模型卡片：两者字段名遵循同一套 A2A JSON，
     * 先序列化成协议卡片 JSON（即 /.well-known 输出的同一份），再按 Nacos 模型反序列化，
     * 不再手写第二套字段映射；以后改卡片只改 A2aServerConfig.agentCard。
     */
    public static AgentCard toNacosCard(org.a2aproject.sdk.spec.AgentCard a2aCard) {
        String cardJson;
        try {
            cardJson = JsonUtil.toJson(a2aCard);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("协议卡片序列化失败", exception);
        }
        AgentCard card = JsonUtils.toObj(cardJson, AgentCard.class);
        // 旧模型顶层 protocolVersion 取接口声明的版本，与 supportedInterfaces 保持一致
        card.setProtocolVersion(a2aCard.supportedInterfaces().getFirst().protocolVersion());
        return card;
    }
}
