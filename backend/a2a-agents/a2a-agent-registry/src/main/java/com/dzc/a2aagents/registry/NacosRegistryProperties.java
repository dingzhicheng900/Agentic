package com.dzc.a2aagents.registry;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 三个 Agent 共用的 Nacos 注册配置，前缀 a2a.nacos。
 * 环境变量契约与 backend/agent 的 NACOS_* 保持一致；NACOS_SERVER_ADDR 留空时不注册。
 */
@ConfigurationProperties(prefix = "a2a.nacos")
public record NacosRegistryProperties(
        String serverAddr,
        String grpcPortOffset,
        String namespace,
        String username,
        String password) {

    public NacosRegistryProperties {
        serverAddr = trimToEmpty(serverAddr);
        grpcPortOffset = trimToEmpty(grpcPortOffset).isEmpty() ? "1000" : grpcPortOffset.trim();
        namespace = trimToEmpty(namespace);
        username = trimToEmpty(username).isEmpty() ? "nacos" : username.trim();
        password = trimToEmpty(password);
    }

    public boolean enabled() {
        return !serverAddr.isEmpty();
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }
}
