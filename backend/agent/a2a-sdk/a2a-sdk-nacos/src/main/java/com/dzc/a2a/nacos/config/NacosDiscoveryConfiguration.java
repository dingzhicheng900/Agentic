package com.dzc.a2a.nacos.config;

import com.dzc.a2a.nacos.discovery.NacosAgentCatalog;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Nacos 客户端发现装配：服务地址留空时创建未启用目录，保持空名单。 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(NacosRegistryProperties.class)
public class NacosDiscoveryConfiguration {

    @Bean(destroyMethod = "close")
    public NacosAgentCatalog nacosAgentCatalog(NacosRegistryProperties properties) {
        if (!properties.enabled()) {
            return new NacosAgentCatalog(null, "");
        }
        return new NacosAgentCatalog(
                NacosClientFactory.createAiService(properties), properties.serverAddr());
    }
}
