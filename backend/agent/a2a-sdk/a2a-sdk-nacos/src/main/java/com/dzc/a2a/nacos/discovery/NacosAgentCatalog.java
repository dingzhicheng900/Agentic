package com.dzc.a2a.nacos.discovery;

import com.alibaba.nacos.api.ai.AgentService;
import com.alibaba.nacos.api.ai.AiService;
import com.alibaba.nacos.api.ai.model.a2a.AgentCardDetailInfo;
import com.alibaba.nacos.api.ai.model.agent.AgentSearchRequest;
import com.alibaba.nacos.api.ai.model.agent.AgentSummary;
import com.alibaba.nacos.api.exception.NacosException;
import com.alibaba.nacos.api.model.Page;
import lombok.extern.slf4j.Slf4j;
import org.a2aproject.sdk.spec.AgentCapabilities;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.a2aproject.sdk.spec.AgentSkill;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Nacos AI Registry 卡片目录：TTL 懒刷新，刷新失败沿用旧快照，启动时预热一次。
 * 快照产出前过筛，只保留实际能调的智能体：协议 1.0.x + JSONRPC 绑定 +
 * 接口地址 https 或回环 http（出站白名单）。
 */
@Slf4j
public class NacosAgentCatalog implements ApplicationRunner {

    /** Nacos AI 服务，null 表示未配置 Nacos：委派链路整体关闭，名单恒空。 */
    private final AiService aiService;
    /** Nacos 地址，仅用于日志与诊断；未启用时为 "(disabled)"。 */
    private final String serverAddr;
    /** 最近一次成功刷新的过筛快照；null 表示尚未成功加载过。 */
    private volatile Map<String, AgentCard> snapshot;
    /** 最近一次成功刷新的时间，与 CACHE_TTL 一起判断是否过期。 */
    private volatile Instant lastRefreshAt;

    private static final int PAGE_SIZE = 100;
    /** 卡片缓存时长：TTL 过期后下次读取触发刷新，刷新失败沿用旧快照。 */
    static final Duration CACHE_TTL = Duration.ofMinutes(5);
    private static final Pattern SUPPORTED_VERSION = Pattern.compile("1\\.0(?:\\.\\d+)?");

    /** aiService 传 null 即未启用模式：不连 Nacos，snapshot 恒为空表。 */
    public NacosAgentCatalog(AiService aiService, String serverAddr) {
        this.aiService = aiService;
        this.serverAddr = aiService == null ? "(disabled)" : serverAddr;
    }

    /** 委派链路是否启用（NACOS_SERVER_ADDR 是否配置）；未启用时工具与名单中间件一并不注册。 */
    public boolean isEnabled() {
        return aiService != null;
    }

    public String getServerAddr() {
        return serverAddr;
    }

    /** 当前可用名单快照：key 是登记名（Nacos agentName），value 是已过筛的官方 SDK 卡片。 */
    public synchronized Map<String, AgentCard> snapshot() {
        if (aiService == null) {
            return Map.of();
        }
        if (snapshot == null) {
            return refresh();
        }
        boolean expired = Instant.now().isAfter(lastRefreshAt.plus(CACHE_TTL));
        if (expired) {
            try {
                return refresh();
            } catch (A2aCatalogException exception) {
                log.warn("刷新 A2A 远端名单失败，继续使用上次缓存，cachedAgents={}", snapshot.size(), exception);
            }
        }
        return snapshot;
    }

    /** 启动预热：失败仅告警，不影响启动，首次读取时会重试。 */
    @Override
    public void run(ApplicationArguments args) {
        if (aiService == null) {
            return;
        }
        try {
            Map<String, AgentCard> loaded = snapshot();
            log.info("已加载 A2A 远端智能体名单，agents={}，cacheTtl={}，nacos={}",
                    loaded.keySet().stream().sorted().toList(), CACHE_TTL, serverAddr);
        } catch (A2aCatalogException exception) {
            log.warn("启动预热 A2A 远端名单失败，首次委派时会重试，nacos={}", serverAddr, exception);
        }
    }

    /** 全量刷新：分页搜索 a2a 协议智能体再逐个读卡；全部成功后原子替换快照，中途失败不破坏旧快照。 */
    private synchronized Map<String, AgentCard> refresh() {
        try {
            AgentService agentService = aiService.agent();
            AgentSearchRequest request = new AgentSearchRequest();
            request.setProtocolsAny(List.of("a2a"));
            request.setPageSize(PAGE_SIZE);
            // Nacos 服务端只返回当前命名空间内可见、已启用且至少有一个在线版本的 Agent；
            // SERVICE 类型端点靠心跳保活，对端下线后下一轮刷新名单自动消失。
            Map<String, AgentCard> refreshed = new LinkedHashMap<>();
            int pageNo = 1;
            Page<AgentSummary> page;
            do {
                request.setPageNo(pageNo);
                page = agentService.searchAgents(request);
                for (AgentSummary summary : page.getPageItems()) {
                    AgentCard card = loadCard(agentService, summary.getAgentName());
                    if (card != null) {
                        refreshed.put(summary.getAgentName(), card);
                    }
                }
                pageNo++;
            } while (pageNo <= page.getPagesAvailable());
            snapshot = Collections.unmodifiableMap(refreshed);
            lastRefreshAt = Instant.now();
            log.info("已刷新 A2A 远端智能体名单，agents={}", refreshed.keySet().stream().sorted().toList());
            return snapshot;
        } catch (NacosException exception) {
            throw new A2aCatalogException("从 Nacos 读取 A2A 远端名单失败", exception);
        }
    }

    private AgentCard loadCard(AgentService agentService, String agentName) throws NacosException {
        AgentCardDetailInfo detail;
        try {
            detail = agentService.getAgentCard(agentName);
        } catch (NacosException exception) {
            // 目录可能仍包含已下线的 Agent，或仅历史在线版本支持 A2A
            if (exception.getErrCode() == NacosException.NOT_FOUND) {
                log.debug("Nacos 上没有可用的 A2A 卡片，跳过 agent={}", agentName);
                return null;
            }
            throw exception;
        }
        AgentCard card = filterSupportedCard(detail);
        if (card == null) {
            log.warn("跳过没有可用 1.0 JSONRPC 接口的智能体，agent={}", agentName);
        }
        return card;
    }

    /** 容器关闭时释放 Nacos 客户端；未启用模式无事可做。 */
    public void close() {
        if (aiService != null) {
            try {
                aiService.shutdown();
            } catch (NacosException exception) {
                log.warn("关闭 Nacos 客户端失败", exception);
            }
        }
    }

    /**
     * 过筛出本服务能调用的官方 SDK 卡片；没有合格接口时返回 null（整只智能体跳过，不致命）。
     * 纯函数：只依赖入参，供单测直接构造 Nacos 模型验证过滤规则。
     */
    public static AgentCard filterSupportedCard(AgentCardDetailInfo info) {
        if (info == null || info.getSupportedInterfaces() == null) {
            return null;
        }
        List<AgentInterface> interfaces = new ArrayList<>();
        String tenant = null;
        for (com.alibaba.nacos.api.ai.model.a2a.AgentInterface item : info.getSupportedInterfaces()) {
            if (item == null
                    || !"JSONRPC".equalsIgnoreCase(item.getProtocolBinding())
                    || item.getProtocolVersion() == null
                    || !SUPPORTED_VERSION.matcher(item.getProtocolVersion()).matches()
                    || !allowedOutboundUrl(item.getUrl())) {
                continue;
            }
            String itemTenant = StringUtils.hasText(item.getTenant()) ? item.getTenant() : null;
            interfaces.add(new AgentInterface("JSONRPC", item.getUrl(), itemTenant, item.getProtocolVersion()));
            if (tenant == null) {
                tenant = itemTenant;
            }
        }
        if (interfaces.isEmpty()) {
            return null;
        }
        return AgentCard.builder()
                .name(orEmpty(info.getName()))
                .description(orEmpty(info.getDescription()))
                .version(orEmpty(info.getVersion()))
                .capabilities(AgentCapabilities.builder()
                        .streaming(info.getCapabilities() != null && Boolean.TRUE.equals(info.getCapabilities().getStreaming()))
                        .pushNotifications(info.getCapabilities() != null
                                && Boolean.TRUE.equals(info.getCapabilities().getPushNotifications()))
                        .extendedAgentCard(info.getCapabilities() != null
                                && Boolean.TRUE.equals(info.getCapabilities().getExtendedAgentCard()))
                        .build())
                .defaultInputModes(orEmpty(info.getDefaultInputModes()))
                .defaultOutputModes(orEmpty(info.getDefaultOutputModes()))
                .skills(skills(info.getSkills()))
                .supportedInterfaces(interfaces)
                .build();
    }

    /** 出站地址白名单：https 任意主机，http 仅回环；拒绝带用户信息、查询串或片段的地址。 */
    public static boolean allowedOutboundUrl(String url) {
        if (!StringUtils.hasText(url)) {
            return false;
        }
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            if (host == null || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) {
                return false;
            }
            if ("https".equalsIgnoreCase(uri.getScheme())) {
                return true;
            }
            if ("http".equalsIgnoreCase(uri.getScheme())) {
                // URI 里 IPv6 主机带方括号（[::1]），两种写法都认
                return host.equals("127.0.0.1") || host.equals("localhost")
                        || host.equals("::1") || host.equals("[::1]");
            }
            return false;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static AgentSkill mapSkill(com.alibaba.nacos.api.ai.model.a2a.AgentSkill skill) {
        return AgentSkill.builder()
                .id(orEmpty(skill.getId()))
                .name(orEmpty(skill.getName()))
                .description(orEmpty(skill.getDescription()))
                .tags(orEmpty(skill.getTags()))
                .examples(skill.getExamples())
                .inputModes(skill.getInputModes())
                .outputModes(skill.getOutputModes())
                .build();
    }

    private static List<AgentSkill> skills(List<com.alibaba.nacos.api.ai.model.a2a.AgentSkill> skills) {
        if (skills == null) {
            return List.of();
        }
        return skills.stream().filter(Objects::nonNull).map(NacosAgentCatalog::mapSkill).toList();
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }

    private static <T> List<T> orEmpty(List<T> values) {
        return values == null ? List.of() : values;
    }

    /** Nacos 读取失败：目录层的受检语义在本服务边界包成非受检异常，由调用方决定沿用旧快照或降级。 */
    public static final class A2aCatalogException extends RuntimeException {
        public A2aCatalogException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
