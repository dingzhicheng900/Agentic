package com.dzc.mastercontrol.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 总控的 Nacos 3 发现配置，前缀 mastercontrol.nacos。
 * 环境变量契约与 backend/agent 的 NACOS_* 保持一致；总控只支持 Nacos 发现，地址必填。
 */
@ConfigurationProperties(prefix = "mastercontrol.nacos")
public record MasterControlNacosProperties(
        String serverAddr,
        String grpcPortOffset,
        String namespace,
        String username,
        String password) {

    public MasterControlNacosProperties {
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
