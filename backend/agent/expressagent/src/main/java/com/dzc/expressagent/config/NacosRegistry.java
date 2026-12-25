package com.dzc.expressagent.config;

import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.ai.AiFactory;
import com.alibaba.nacos.api.ai.AiService;
import com.alibaba.nacos.api.ai.model.a2a.AgentCard;
import com.alibaba.nacos.api.exception.NacosException;
import com.alibaba.nacos.api.utils.json.JsonUtils;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.a2aproject.sdk.jsonrpc.common.json.JsonProcessingException;
import org.a2aproject.sdk.jsonrpc.common.json.JsonUtil;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Properties;

/**
 * 启动时把卡片与 JSONRPC 端点注册进 Nacos AI Registry，供 webagent 的 a2a_delegate 动态发现。
 * 注册类型用 SERVICE：端点走心跳保活，本服务下线后 Nacos 名单自动消失。
 * 卡片内容不在本类维护：直接把 A2aServerConfig 的协议卡片序列化成 A2A 1.0 JSON 再转成 Nacos 模型，
 * 登记名同样取自卡片 name（必须是 ASCII，Nacos 有命名校验，中文会被拒），卡片与登记名天然一致。
 * NACOS_SERVER_ADDR 留空 = 不注册，本地卡片端点不受影响。
 */
@Slf4j
@Component
public class NacosRegistry implements ApplicationRunner {

    /** Nacos 注册类型取值只有 URL 与 SERVICE；SERVICE 才有心跳在线语义。 */
    private static final String REGISTRATION_TYPE_SERVICE = "SERVICE";

    private final NacosRegistryProperties properties;
    /** 协议卡片（A2A SDK 类型）：与 Nacos 模型类同名，这里用全限定名避免 import 冲突。 */
    private final org.a2aproject.sdk.spec.AgentCard a2aCard;
    private final AiService aiService;

    public NacosRegistry(NacosRegistryProperties properties,
            org.a2aproject.sdk.spec.AgentCard a2aCard) {
        this.properties = properties;
        this.a2aCard = a2aCard;
        if (!properties.enabled()) {
            this.aiService = null;
            return;
        }
        Properties client = new Properties();
        client.setProperty(PropertyKeyConst.SERVER_ADDR, properties.serverAddr());
        client.setProperty("nacos.server.grpc.port.offset", properties.grpcPortOffset());
        if (StringUtils.hasText(properties.namespace())) {
            client.setProperty(PropertyKeyConst.NAMESPACE, properties.namespace());
        }
        client.setProperty(PropertyKeyConst.USERNAME, StringUtils.hasText(properties.username()) ? properties.username() : "nacos");
        if (StringUtils.hasText(properties.password())) {
            client.setProperty(PropertyKeyConst.PASSWORD, properties.password());
        }
        try {
            this.aiService = AiFactory.createAiService(client);
        } catch (NacosException exception) {
            throw new IllegalStateException("创建 Nacos 客户端失败，NACOS_SERVER_ADDR=" + properties.serverAddr(), exception);
        }
    }

    /** 注册失败只记错误不阻断启动：本地卡片端点照常服务，总控下一轮刷新会再看不见它。 */
    @Override
    public void run(ApplicationArguments args) {
        if (aiService == null) {
            log.info("NACOS_SERVER_ADDR 未配置，跳过 Nacos 注册，保持本地直连模式");
            return;
        }
        try {
            aiService.agent().releaseAgentCard(nacosCard(), REGISTRATION_TYPE_SERVICE, true);
            aiService.agent().registerAgentEndpoint(a2aCard.name(), a2aCard.version(),
                    properties.address(), properties.port(), "JSONRPC", "/a2a", false);
            log.info("已注册到 Nacos：{}({}) 端点 {}:{}{}，命名空间={}，注册类型={}",
                    a2aCard.name(), a2aCard.version(), properties.address(), properties.port(), "/a2a",
                    properties.namespace().isEmpty() ? "public" : properties.namespace(), REGISTRATION_TYPE_SERVICE);
        } catch (NacosException exception) {
            log.error("Nacos 注册失败，a2a_delegate 将发现不了快递小助；本地卡片端点不受影响", exception);
        }
    }

    /** 优雅停机先注销端点再关客户端；注销失败也没关系，心跳断掉后 Nacos 会自动把它判为下线。 */
    @PreDestroy
    public void shutdown() {
        if (aiService == null) {
            return;
        }
        try {
            aiService.agent().deregisterAgentEndpoint(a2aCard.name(), a2aCard.version(),
                    properties.address(), properties.port());
            log.info("已从 Nacos 注销端点：{} {}:{}", a2aCard.name(), properties.address(), properties.port());
        } catch (NacosException exception) {
            log.warn("Nacos 注销失败，端点会随心跳超时自动下线", exception);
        } finally {
            try {
                aiService.shutdown();
            } catch (NacosException exception) {
                throw new IllegalStateException("关闭 Nacos 客户端失败", exception);
            }
        }
    }

    /**
     * 由协议卡片机械转换的 Nacos 模型卡片：两者字段名遵循同一套 A2A JSON，
     * 先序列化成协议卡片 JSON（即 /.well-known 输出的同一份），再按 Nacos 模型反序列化，
     * 不再手写第二套字段映射；以后改卡片只改 A2aServerConfig.agentCard。
     */
    AgentCard nacosCard() {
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
