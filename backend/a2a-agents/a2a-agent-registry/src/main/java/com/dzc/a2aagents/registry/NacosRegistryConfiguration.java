package com.dzc.a2aagents.registry;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** 注册配置装配；NacosAgentRegistrar 由组件扫描发现。 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(NacosRegistryProperties.class)
public class NacosRegistryConfiguration {
}
