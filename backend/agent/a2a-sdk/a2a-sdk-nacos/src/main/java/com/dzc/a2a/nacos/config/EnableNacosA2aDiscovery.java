package com.dzc.a2a.nacos.config;

import org.springframework.context.annotation.Import;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 启用 Nacos 客户端发现目录：按 a2a.nacos.* 配置创建 NacosAgentCatalog。 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Import(NacosDiscoveryConfiguration.class)
public @interface EnableNacosA2aDiscovery {
}
