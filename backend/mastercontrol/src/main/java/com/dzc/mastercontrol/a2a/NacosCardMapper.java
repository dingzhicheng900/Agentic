package com.dzc.mastercontrol.a2a;

import com.alibaba.nacos.api.ai.model.a2a.AgentCardDetailInfo;
import com.alibaba.nacos.api.ai.model.a2a.AgentInterface;
import com.alibaba.nacos.api.ai.model.a2a.AgentSkill;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 把 Nacos 3 的 AgentCard 转成总控发现模型。
 * 同时兼容 1.0 的 supportedInterfaces 与旧卡片的 url / protocolVersion / preferredTransport，
 * 只保留总控实际能调的 JSONRPC 接口，并把完整端点 URL 还原成客户端需要的 base URL。
 */
public final class NacosCardMapper {

    private static final String JSONRPC = "JSONRPC";
    private static final String ENDPOINT_SUFFIX = "/a2a";

    private NacosCardMapper() {
    }

    public static Optional<DiscoveredAgent> map(AgentCardDetailInfo card) {
        if (card == null || !StringUtils.hasText(card.getName())) {
            return Optional.empty();
        }
        Map<String, DiscoveredInterface> interfaces = new LinkedHashMap<>();
        if (card.getSupportedInterfaces() != null) {
            for (AgentInterface item : card.getSupportedInterfaces()) {
                addInterface(interfaces, item);
            }
        }
        addLegacyInterface(interfaces, card);
        if (interfaces.isEmpty()) {
            return Optional.empty();
        }
        List<DiscoveredSkill> skills = skills(card.getSkills());
        return Optional.of(new DiscoveredAgent(
                card.getName().trim(),
                orEmpty(card.getDescription()),
                orEmpty(card.getVersion()),
                List.copyOf(interfaces.values()),
                skills));
    }

    private static void addInterface(Map<String, DiscoveredInterface> interfaces, AgentInterface item) {
        if (item == null || !StringUtils.hasText(item.getUrl())) {
            return;
        }
        String binding = StringUtils.hasText(item.getProtocolBinding())
                ? item.getProtocolBinding()
                : item.getTransport();
        if (!JSONRPC.equalsIgnoreCase(binding)) {
            return;
        }
        String protocol = normalizeProtocol(item.getProtocolVersion());
        String baseUrl = baseUrl(item.getUrl());
        if (protocol == null || baseUrl == null) {
            return;
        }
        interfaces.putIfAbsent(protocol + "|" + item.getUrl(),
                new DiscoveredInterface(protocol, item.getUrl(), baseUrl));
    }

    private static void addLegacyInterface(Map<String, DiscoveredInterface> interfaces, AgentCardDetailInfo card) {
        if (!StringUtils.hasText(card.getUrl())) {
            return;
        }
        if (StringUtils.hasText(card.getPreferredTransport())
                && !JSONRPC.equalsIgnoreCase(card.getPreferredTransport())) {
            return;
        }
        String protocol = normalizeProtocol(card.getProtocolVersion());
        String baseUrl = baseUrl(card.getUrl());
        if (protocol == null || baseUrl == null) {
            return;
        }
        interfaces.putIfAbsent(protocol + "|" + card.getUrl(),
                new DiscoveredInterface(protocol, card.getUrl(), baseUrl));
    }

    /** 把 0.2.5 / 0.3.x / 1.0.x 归一成客户端注册表使用的 0.2.5 / 0.3 / 1.0。 */
    static String normalizeProtocol(String version) {
        if (!StringUtils.hasText(version)) {
            return null;
        }
        String value = version.trim();
        if ("0.2.5".equals(value)) {
            return "0.2.5";
        }
        if (value.startsWith("0.3")) {
            return "0.3";
        }
        if (value.startsWith("1.0")) {
            return "1.0";
        }
        return null;
    }

    /** 端点 URL 通常是 http://host:port/a2a，客户端需要去掉 /a2a 后的 base URL 才能发现卡片。 */
    static String baseUrl(String endpointUrl) {
        try {
            URI uri = URI.create(endpointUrl);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (host == null || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
                return null;
            }
            String path = uri.getPath();
            if (path != null && path.endsWith(ENDPOINT_SUFFIX)) {
                path = path.substring(0, path.length() - ENDPOINT_SUFFIX.length());
            } else {
                path = "";
            }
            if ("/".equals(path)) {
                path = "";
            }
            return new URI(scheme, null, host, uri.getPort(),
                    path.isEmpty() ? null : path, null, null).toString();
        } catch (Exception exception) {
            return null;
        }
    }

    private static List<DiscoveredSkill> skills(List<AgentSkill> skills) {
        if (skills == null) {
            return List.of();
        }
        List<DiscoveredSkill> result = new ArrayList<>();
        for (AgentSkill skill : skills) {
            if (skill == null) {
                continue;
            }
            result.add(new DiscoveredSkill(orEmpty(skill.getName()), orEmpty(skill.getDescription())));
        }
        return result;
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }
}
