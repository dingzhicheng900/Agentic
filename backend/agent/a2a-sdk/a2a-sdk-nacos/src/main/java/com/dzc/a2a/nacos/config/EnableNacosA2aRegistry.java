package com.dzc.a2a.nacos.config;

import org.springframework.context.annotation.Import;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 启用 Nacos 服务端注册：业务模块提供一个或多个 {@code AgentCard} Bean，
 * 启动时逐张注册卡片与 JSONRPC 端点，停机时逐张注销并关闭客户端。
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Import(NacosRegistryConfiguration.class)
public @interface EnableNacosA2aRegistry {
}
