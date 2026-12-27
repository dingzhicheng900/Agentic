package com.dzc.expressagent.config.nacos;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Nacos 注册的一组相关配置，前缀 expressagent.nacos，由 NacosClientFactory 与 NacosRegistry 消费。
 * 真实来源仍是 agent/.env 的环境变量契约：NACOS_* 是与 webagent、a2a 网关共用的键（不可改名），
 * 它们先经 application.yml 的占位符别名成
 * expressagent.nacos.* 的 kebab-case 键，再由 relaxed binding 注入本类——直接拿 prefix 绑
 * NACOS_SERVER_ADDR 这类大写下划线键是对不上的（会被解析成 nacos.server.addr 三段名）。
 * 登记名与端点地址不在这里配置：登记名取自协议卡片 name，端点从卡片 supportedInterfaces 推导，避免多处不一致。
 */
@ConfigurationProperties(prefix = "expressagent.nacos")
public record NacosRegistryProperties(

        /* Nacos 服务地址；留空 = 不注册，保持本地直连模式。 */
        String serverAddr,

        /* Nacos gRPC 端口偏移，与总控网关同一取值。 */
        String grpcPortOffset,

        /* Nacos 命名空间；留空 = public 命名空间。 */
        String namespace,

        /* Nacos 用户名，默认 nacos。 */
        String username,

        /* Nacos 密码；留空则不带该属性，public 命名空间无需鉴权。 */
        String password) {

    public NacosRegistryProperties {
        serverAddr = trimToEmpty(serverAddr);
        grpcPortOffset = trimToEmpty(grpcPortOffset).isEmpty() ? "1000" : grpcPortOffset.trim();
        namespace = trimToEmpty(namespace);
        username = trimToEmpty(username).isEmpty() ? "nacos" : username.trim();
        password = trimToEmpty(password);
    }

    /** 是否启用 Nacos 注册：NACOS_SERVER_ADDR 留空 = 不注册。 */
    public boolean enabled() {
        return !serverAddr.isEmpty();
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }
}
