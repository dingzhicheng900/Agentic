package com.dzc.a2a.nacos.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Nacos 3 AI Registry 配置，前缀 a2a.nacos。
 * 真实来源仍是各工程 .env 的 NACOS_* 环境变量契约，由 application.yml 占位符别名成 kebab-case 键。
 */
@ConfigurationProperties(prefix = "a2a.nacos")
public record NacosRegistryProperties(
        /* Nacos 服务地址；留空 = 不启用注册/发现，保持本地直连模式。 */
        String serverAddr,
        /* Nacos gRPC 端口偏移，默认 1000。 */
        String grpcPortOffset,
        /* Nacos 命名空间；留空 = public 命名空间。 */
        String namespace,
        /* Nacos 用户名，默认 nacos。 */
        String username,
        /* Nacos 密码；留空则不带该属性。 */
        String password) {

    public NacosRegistryProperties {
        serverAddr = trimToEmpty(serverAddr);
        grpcPortOffset = trimToEmpty(grpcPortOffset).isEmpty() ? "1000" : grpcPortOffset.trim();
        namespace = trimToEmpty(namespace);
        username = trimToEmpty(username).isEmpty() ? "nacos" : username.trim();
        password = trimToEmpty(password);
    }

    /** 是否启用 Nacos：NACOS_SERVER_ADDR 留空 = 不启用。 */
    public boolean enabled() {
        return !serverAddr.isEmpty();
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }
}
