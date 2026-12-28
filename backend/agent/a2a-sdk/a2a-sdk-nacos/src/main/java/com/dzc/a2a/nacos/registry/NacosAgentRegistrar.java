package com.dzc.a2a.nacos.registry;

import com.alibaba.nacos.api.ai.AiService;
import com.alibaba.nacos.api.exception.NacosException;
import lombok.extern.slf4j.Slf4j;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 向 Nacos AI Registry 注册协议卡片与端点，以及停机时注销。
 * 支持同一应用注册多张卡片：逐张注册、逐张注销，单张失败不影响其余卡片。
 * 端点信息从卡片自身的 supportedInterfaces 推导，保证卡片公布的地址与登记端点同源；
 * 不持有 Spring 生命周期，客户端由 NacosRegistry 在停机时通过本类关闭。
 */
@Slf4j
public class NacosAgentRegistrar {

    /** Nacos 注册类型取值只有 URL 与 SERVICE；SERVICE 才有心跳在线语义。 */
    private static final String REGISTRATION_TYPE_SERVICE = "SERVICE";
    private static final String DEFAULT_ENDPOINT_PATH = "/a2a";
    private static final int HTTP_PORT = 80;
    private static final int HTTPS_PORT = 443;

    private final AiService aiService;
    private final List<RegisteredAgent> agents;

    public NacosAgentRegistrar(AiService aiService, List<AgentCard> a2aCards) {
        if (a2aCards == null || a2aCards.isEmpty()) {
            throw new IllegalArgumentException("Nacos 注册至少需要一张 AgentCard");
        }
        this.aiService = aiService;
        Map<String, RegisteredAgent> unique = new LinkedHashMap<>();
        for (AgentCard card : a2aCards) {
            if (card == null) {
                throw new IllegalArgumentException("AgentCard 不能为空");
            }
            String key = card.name() + "@" + card.version();
            if (unique.putIfAbsent(key, new RegisteredAgent(card, resolveEndpoint(card))) != null) {
                throw new IllegalArgumentException("Nacos 卡片名与版本重复：" + key);
            }
        }
        this.agents = new ArrayList<>(unique.values());
    }

    /** 注册失败只记错误不阻断启动：本地卡片端点照常服务，调用方下一轮刷新会再看不见它。 */
    public void register(String namespace) {
        for (RegisteredAgent agent : agents) {
            AgentCard card = agent.card();
            Endpoint endpoint = agent.endpoint();
            try {
                aiService.agent().releaseAgentCard(
                        NacosAgentCardConverter.toNacosCard(card), REGISTRATION_TYPE_SERVICE, true);
                aiService.agent().registerAgentEndpoint(card.name(), card.version(),
                        endpoint.host(), endpoint.port(), endpoint.protocolBinding(), endpoint.path(), false);
                log.info("已注册到 Nacos：{}({}) 端点 {}:{}{}，命名空间={}，注册类型={}",
                        card.name(), card.version(), endpoint.host(), endpoint.port(), endpoint.path(),
                        namespace.isEmpty() ? "public" : namespace, REGISTRATION_TYPE_SERVICE);
            } catch (NacosException exception) {
                log.error("Nacos 注册失败，agent={} 本地卡片端点不受影响", card.name(), exception);
            }
        }
    }

    /** 优雅停机逐张注销端点再关客户端；注销失败也没关系，心跳断掉后 Nacos 会自动把它判为下线。 */
    public void deregisterAndClose() {
        try {
            for (RegisteredAgent agent : agents) {
                AgentCard card = agent.card();
                Endpoint endpoint = agent.endpoint();
                try {
                    aiService.agent().deregisterAgentEndpoint(card.name(), card.version(),
                            endpoint.host(), endpoint.port());
                    log.info("已从 Nacos 注销端点：{} {}:{}{}", card.name(), endpoint.host(), endpoint.port(),
                            endpoint.path());
                } catch (NacosException exception) {
                    log.warn("Nacos 注销失败，agent={} 端点会随心跳超时自动下线", card.name(), exception);
                }
            }
        } finally {
            try {
                aiService.shutdown();
            } catch (NacosException exception) {
                log.warn("关闭 Nacos 客户端失败", exception);
            }
        }
    }

    /**
     * 取卡片首个（首选）接口解析登记端点：协议绑定直接沿用卡片声明，
     * 主机/端口/路径取自接口 URL，缺端口按协议默认值补齐，缺路径退回 /a2a。
     */
    static Endpoint resolveEndpoint(AgentCard a2aCard) {
        AgentInterface preferred = a2aCard.supportedInterfaces().getFirst();
        URI uri = parseUri(preferred.url());
        String path = uri.getPath() == null || uri.getPath().isBlank() ? DEFAULT_ENDPOINT_PATH : uri.getPath();
        return new Endpoint(preferred.protocolBinding(), uri.getHost(), port(uri), path);
    }

    private static URI parseUri(String url) {
        try {
            URI uri = URI.create(url);
            if (uri.getHost() == null || uri.getScheme() == null) {
                throw new IllegalStateException("卡片接口地址缺少主机或协议：" + url);
            }
            return uri;
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("卡片接口地址格式非法：" + url, exception);
        }
    }

    private static int port(URI uri) {
        if (uri.getPort() != -1) {
            return uri.getPort();
        }
        return "https".equalsIgnoreCase(uri.getScheme()) ? HTTPS_PORT : HTTP_PORT;
    }

    /** Nacos 端点登记的四要素：协议绑定、主机、端口、路径。 */
    record Endpoint(String protocolBinding, String host, int port, String path) {
    }

    /** 单张卡片的注册上下文：卡片与由它推导出的端点。 */
    private record RegisteredAgent(AgentCard card, Endpoint endpoint) {
    }
}
