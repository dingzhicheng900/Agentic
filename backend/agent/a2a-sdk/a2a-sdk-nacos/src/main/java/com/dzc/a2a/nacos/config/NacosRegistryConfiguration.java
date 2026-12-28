package com.dzc.a2a.nacos.config;

import com.dzc.a2a.nacos.registry.NacosRegistry;
import org.a2aproject.sdk.spec.AgentCard;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/** Nacos 服务端注册装配：收集业务模块提供的全部协议卡片构造注册器。 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(NacosRegistryProperties.class)
public class NacosRegistryConfiguration {

    @Bean
    public NacosRegistry nacosRegistry(NacosRegistryProperties properties, ObjectProvider<AgentCard> cards) {
        List<AgentCard> a2aCards = cards.orderedStream().toList();
        if (a2aCards.isEmpty()) {
            throw new IllegalStateException("Nacos 注册至少需要一个 AgentCard Bean");
        }
        return new NacosRegistry(properties, a2aCards);
    }
}
