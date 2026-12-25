package com.dzc.expressagent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/**
 * Nacos 注册的一组相关配置，前缀 expressagent.nacos，由 NacosRegistry 独家消费。
 * 真实来源仍是 agent/.env 的环境变量契约：NACOS_* 是与 webagent、a2a 网关共用的键（不可改名），
 * 它们先经 application.yml 的占位符别名成
 * expressagent.nacos.* 的 kebab-case 键，再由 relaxed binding 注入本类——直接拿 prefix 绑
 * NACOS_SERVER_ADDR 这类大写下划线键是对不上的（会被解析成 nacos.server.addr 三段名）。
 * 登记名不在这里配置，直接取自协议卡片的 name，避免两处名字不一致。
 */
@ConfigurationProperties(prefix = "expressagent.nacos")
public record NacosRegistryProperties(

        /** Nacos 服务地址；留空 = 不注册，保持本地直连模式。 */
        String serverAddr,

        /** Nacos gRPC 端口偏移，与总控网关同一取值。 */
        String grpcPortOffset,

        /** Nacos 命名空间；留空 = public 命名空间。 */
        String namespace,

        /** Nacos 用户名，默认 nacos。 */
        String username,

        /** Nacos 密码；留空则不带该属性，public 命名空间无需鉴权。 */
        String password,

        /** 端点注册的监听地址，别名 server.address。 */
        String address,

        /** 端点注册的监听端口，别名 server.port。 */
        int port) {

    /** 是否启用 Nacos 注册：NACOS_SERVER_ADDR 留空 = 不注册。 */
    public boolean enabled() {
        return StringUtils.hasText(serverAddr);
    }
}
