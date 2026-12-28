package com.dzc.a2a.nacos.config;

import com.dzc.a2a.nacos.registry.NacosRegistry;
import org.a2aproject.sdk.spec.AgentCard;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Nacos 服务端注册装配：由业务模块提供的协议卡片构造注册器。 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(NacosRegistryProperties.class)
public class NacosRegistryConfiguration {

    @Bean
    public NacosRegistry nacosRegistry(NacosRegistryProperties properties, AgentCard a2aCard) {
        return new NacosRegistry(properties, a2aCard);
    }
}
