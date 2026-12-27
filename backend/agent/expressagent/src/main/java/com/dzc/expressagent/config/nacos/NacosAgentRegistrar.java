package com.dzc.expressagent.config.nacos;

import com.alibaba.nacos.api.ai.AiService;
import com.alibaba.nacos.api.exception.NacosException;
import lombok.extern.slf4j.Slf4j;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;

import java.net.URI;

/**
 * 向 Nacos AI Registry 注册协议卡片与端点，以及停机时注销。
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
    private final AgentCard a2aCard;
    private final Endpoint endpoint;

    public NacosAgentRegistrar(AiService aiService, AgentCard a2aCard) {
        this.aiService = aiService;
        this.a2aCard = a2aCard;
        this.endpoint = resolveEndpoint(a2aCard);
    }

    /** 注册失败只记错误不阻断启动：本地卡片端点照常服务，总控下一轮刷新会再看不见它。 */
    public void register(String namespace) {
        try {
            aiService.agent().releaseAgentCard(NacosAgentCardConverter.toNacosCard(a2aCard), REGISTRATION_TYPE_SERVICE, true);
            aiService.agent().registerAgentEndpoint(a2aCard.name(), a2aCard.version(),
                    endpoint.host(), endpoint.port(), endpoint.protocolBinding(), endpoint.path(), false);
            log.info("已注册到 Nacos：{}({}) 端点 {}:{}{}，命名空间={}，注册类型={}",
                    a2aCard.name(), a2aCard.version(), endpoint.host(), endpoint.port(), endpoint.path(),
                    namespace.isEmpty() ? "public" : namespace, REGISTRATION_TYPE_SERVICE);
        } catch (NacosException exception) {
            log.error("Nacos 注册失败，a2a_delegate 将发现不了快递小助；本地卡片端点不受影响", exception);
        }
    }

    /** 优雅停机先注销端点再关客户端；注销失败也没关系，心跳断掉后 Nacos 会自动把它判为下线。 */
    public void deregisterAndClose() {
        try {
            aiService.agent().deregisterAgentEndpoint(a2aCard.name(), a2aCard.version(),
                    endpoint.host(), endpoint.port());
            log.info("已从 Nacos 注销端点：{} {}:{}{}", a2aCard.name(), endpoint.host(), endpoint.port(),
                    endpoint.path());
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
}
