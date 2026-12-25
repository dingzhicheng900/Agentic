package com.dzc.expressagent.config;

import com.alibaba.nacos.api.ai.model.a2a.AgentCard;
import com.alibaba.nacos.api.ai.utils.A2aAgentCardUtils;
import com.alibaba.nacos.api.utils.json.JsonUtils;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.a2aproject.sdk.jsonrpc.common.json.JsonProcessingException;
import org.a2aproject.sdk.jsonrpc.common.json.JsonUtil;
import org.a2aproject.sdk.server.AgentCardValidator;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 卡片契约测试：协议卡片满足官方 SDK 与 golden 快照，
 * Nacos 模型由同一张卡片机械投影而来，归一化后两条通道的核心语义一致。
 */
class NacosRegistryTest {

    private static final String PUBLIC_URL = "http://127.0.0.1:18083/a2a";

    /** A2A 1.0 卡片的核心字段：两条通道必须逐项一致，将来新增字段要先改这里和 golden。 */
    private static final List<String> CORE_FIELDS = List.of(
            "name", "description", "version", "capabilities",
            "defaultInputModes", "defaultOutputModes", "skills", "supportedInterfaces",
            "preferredTransport");

    @Test
    void protocolCardPassesOfficialSdkAndGoldenContract() throws JsonProcessingException {
        org.a2aproject.sdk.spec.AgentCard card = A2aServerConfig.buildAgentCard(PUBLIC_URL);

        // 官方 SDK 校验：声明的传输必须在本工程 classpath 上可用
        AgentCardValidator.validateTransportConfiguration(card);
        // 官方 SDK 序列化再反序列化应还原同一张卡片（record 相等即全字段一致）
        String cardJson = JsonUtil.toJson(card);
        assertEquals(card, JsonUtil.fromJson(cardJson, org.a2aproject.sdk.spec.AgentCard.class));
        // golden 快照锁定对外 JSON，卡片内容变化必须显式改快照
        assertEquals(parse(goldenCardJson()), JsonParser.parseString(cardJson));
    }

    @Test
    void nacosCardKeepsProtocolCardSemantics() throws Exception {
        org.a2aproject.sdk.spec.AgentCard protocolCard = A2aServerConfig.buildAgentCard(PUBLIC_URL);
        NacosRegistry registry = new NacosRegistry(disabledProperties(), protocolCard);

        AgentCard nacosCard = registry.nacosCard();

        // 官方 Nacos 校验器接受这张卡片
        A2aAgentCardUtils.validateAgentCard(nacosCard);
        // 服务端归一化行为：旧字段由 1.0 的 supportedInterfaces 反推
        A2aAgentCardUtils.normalizeAgentCard(nacosCard);
        assertEquals("1.0", nacosCard.getProtocolVersion());
        assertEquals("JSONRPC", nacosCard.getPreferredTransport());
        assertEquals(PUBLIC_URL, nacosCard.getUrl());

        JsonObject protocolJson = parse(toJson(protocolCard));
        JsonObject nacosJson = parse(JsonUtils.toJson(nacosCard));
        assertEquals(protocolJson.keySet(), new LinkedHashSet<>(CORE_FIELDS));
        // 两边都投影到 A2A 1.0 核心字段后比较：Nacos 多出的旧字段（transport/url 等）不参与语义比较
        assertEquals(canonicalA2a10(protocolJson), canonicalA2a10(nacosJson));
        assertNotNull(nacosCard.getSupportedInterfaces().getFirst().getProtocolVersion());
        assertEquals("1.0", nacosCard.getSupportedInterfaces().getFirst().getProtocolVersion());
        assertTrue(nacosCard.getCapabilities().getStreaming());
    }

    /** 把字节流/对象都投影成 A2A 1.0 的核心语义，屏蔽 Nacos 模型特有的旧字段与 null。 */
    private static JsonObject canonicalA2a10(JsonObject source) {
        JsonObject result = new JsonObject();
        result.add("name", source.get("name"));
        result.add("description", source.get("description"));
        result.add("version", source.get("version"));
        JsonObject capabilities = source.getAsJsonObject("capabilities");
        JsonObject canonicalCapabilities = new JsonObject();
        canonicalCapabilities.add("streaming", capabilities.get("streaming"));
        canonicalCapabilities.add("pushNotifications", capabilities.get("pushNotifications"));
        canonicalCapabilities.add("extendedAgentCard", capabilities.get("extendedAgentCard"));
        result.add("capabilities", canonicalCapabilities);
        result.add("defaultInputModes", source.get("defaultInputModes"));
        result.add("defaultOutputModes", source.get("defaultOutputModes"));
        JsonArray canonicalSkills = new JsonArray();
        for (JsonElement element : source.getAsJsonArray("skills")) {
            JsonObject skill = element.getAsJsonObject();
            JsonObject canonicalSkill = new JsonObject();
            canonicalSkill.add("id", skill.get("id"));
            canonicalSkill.add("name", skill.get("name"));
            canonicalSkill.add("description", skill.get("description"));
            canonicalSkill.add("tags", skill.get("tags"));
            canonicalSkill.add("examples", skill.get("examples"));
            canonicalSkills.add(canonicalSkill);
        }
        result.add("skills", canonicalSkills);
        JsonArray canonicalInterfaces = new JsonArray();
        for (JsonElement element : source.getAsJsonArray("supportedInterfaces")) {
            JsonObject item = element.getAsJsonObject();
            JsonObject canonicalInterface = new JsonObject();
            canonicalInterface.add("protocolBinding", item.get("protocolBinding"));
            canonicalInterface.add("url", item.get("url"));
            canonicalInterface.add("protocolVersion", item.get("protocolVersion"));
            JsonElement tenant = item.get("tenant");
            if (tenant != null && !tenant.isJsonNull()) {
                canonicalInterface.add("tenant", tenant);
            }
            canonicalInterfaces.add(canonicalInterface);
        }
        result.add("supportedInterfaces", canonicalInterfaces);
        result.add("preferredTransport", source.get("preferredTransport"));
        return result;
    }

    private static NacosRegistryProperties disabledProperties() {
        return new NacosRegistryProperties("", "1000", "", "nacos", "", "127.0.0.1", 18083);
    }

    private static String goldenCardJson() {
        try (InputStream stream = NacosRegistryTest.class.getResourceAsStream(
                "/contracts/express-agent-card.json")) {
            if (stream == null) {
                throw new IllegalStateException("缺少 golden 卡片 /contracts/express-agent-card.json");
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException("读取 golden 卡片失败", exception);
        }
    }

    private static JsonObject parse(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static String toJson(org.a2aproject.sdk.spec.AgentCard card) {
        try {
            return JsonUtil.toJson(card);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("协议卡片序列化失败", exception);
        }
    }
}
