package com.dzc.a2aagents.registry;

import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.ai.AiFactory;
import com.alibaba.nacos.api.ai.AiService;
import com.alibaba.nacos.api.ai.model.a2a.AgentCard;
import com.alibaba.nacos.api.exception.NacosException;
import com.dzc.a2aagents.spi.AgentCardInfo;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Properties;

/**
 * 启动时把当前协议的 AgentCard 与 JSONRPC 运行时端点注册进 Nacos 3 AI Registry。
 * 注册类型用 SERVICE：端点靠心跳保活，进程退出后 Nacos 自动将其判为下线。
 * NACOS_SERVER_ADDR 留空时跳过注册，方便协议回环测试离线运行。
 */
@Slf4j
@Component
public class NacosAgentRegistrar implements ApplicationRunner {

    private static final String REGISTRATION_TYPE_SERVICE = "SERVICE";
    private static final String TRANSPORT = "JSONRPC";
    private static final String DEFAULT_ENDPOINT_PATH = "/a2a";

    private final NacosRegistryProperties properties;
    private final AgentCardInfo cardInfo;
    private final String protocol;
    private final String publicUrl;
    private final AiService aiService;
    private final URI publicUri;

    public NacosAgentRegistrar(NacosRegistryProperties properties,
            AgentCardInfo cardInfo,
            @Value("${a2a.protocol}") String protocol,
            @Value("${a2a.public-url}") String publicUrl) {
        this.properties = properties;
        this.cardInfo = cardInfo;
        this.protocol = protocol;
        this.publicUrl = publicUrl;
        if (!properties.enabled()) {
            this.aiService = null;
            this.publicUri = null;
            return;
        }
        this.publicUri = parsePublicUri(publicUrl);
        this.aiService = createAiService(properties);
    }

    @Override
    public void run(ApplicationArguments args) {
        if (aiService == null) {
            log.info("NACOS_SERVER_ADDR 未配置，跳过 Nacos 注册，Agent 仅提供本地 A2A 端点");
            return;
        }
        AgentCard card = NacosAgentCardFactory.create(cardInfo, protocol, publicUrl);
        try {
            aiService.agent().releaseAgentCard(card, REGISTRATION_TYPE_SERVICE, true);
            aiService.agent().registerAgentEndpoint(cardInfo.name(), cardInfo.version(),
                    publicUri.getHost(), port(), TRANSPORT, endpointPath(), false);
            log.info("已注册到 Nacos：{}({}) 协议={} 端点={}，命名空间={}，注册类型={}",
                    cardInfo.name(), cardInfo.version(), card.getProtocolVersion(), publicUrl,
                    properties.namespace().isEmpty() ? "public" : properties.namespace(),
                    REGISTRATION_TYPE_SERVICE);
        } catch (NacosException exception) {
            throw new IllegalStateException("Nacos 注册失败，agent=" + cardInfo.name(), exception);
        }
    }

    /** 优雅停机先注销端点再关客户端；注销失败也没关系，心跳断掉后 Nacos 会自动判为下线。 */
    @PreDestroy
    public void shutdown() {
        if (aiService == null) {
            return;
        }
        try {
            aiService.agent().deregisterAgentEndpoint(cardInfo.name(), cardInfo.version(),
                    publicUri.getHost(), port());
            log.info("已从 Nacos 注销端点：{} {}", cardInfo.name(), publicUrl);
        } catch (NacosException exception) {
            log.warn("Nacos 注销失败，端点会随心跳超时自动下线", exception);
        } finally {
            try {
                aiService.shutdown();
            } catch (NacosException exception) {
                log.warn("关闭 Nacos 客户端失败", exception);
            }
        }
    }

    private int port() {
        if (publicUri.getPort() != -1) {
            return publicUri.getPort();
        }
        return "https".equalsIgnoreCase(publicUri.getScheme()) ? 443 : 80;
    }

    private String endpointPath() {
        String path = publicUri.getPath();
        return path == null || path.isBlank() ? DEFAULT_ENDPOINT_PATH : path;
    }

    private static URI parsePublicUri(String publicUrl) {
        try {
            URI uri = URI.create(publicUrl);
            if (uri.getHost() == null || uri.getScheme() == null) {
                throw new IllegalStateException("a2a.public-url 缺少主机或协议：" + publicUrl);
            }
            return uri;
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("a2a.public-url 格式非法：" + publicUrl, exception);
        }
    }

    private static AiService createAiService(NacosRegistryProperties properties) {
        Properties client = new Properties();
        client.setProperty(PropertyKeyConst.SERVER_ADDR, properties.serverAddr());
        client.setProperty("nacos.server.grpc.port.offset", properties.grpcPortOffset());
        if (!properties.namespace().isEmpty()) {
            client.setProperty(PropertyKeyConst.NAMESPACE, properties.namespace());
        }
        client.setProperty(PropertyKeyConst.USERNAME, properties.username());
        if (!properties.password().isEmpty()) {
            client.setProperty(PropertyKeyConst.PASSWORD, properties.password());
        }
        try {
            return AiFactory.createAiService(client);
        } catch (NacosException exception) {
            throw new IllegalStateException("创建 Nacos 客户端失败，NACOS_SERVER_ADDR=" + properties.serverAddr(),
                    exception);
        }
    }
}
