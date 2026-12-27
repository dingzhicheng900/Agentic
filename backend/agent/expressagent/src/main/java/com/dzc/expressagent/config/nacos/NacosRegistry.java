package com.dzc.expressagent.config.nacos;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.a2aproject.sdk.spec.AgentCard;
import org.jspecify.annotations.NonNull;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 启动时把卡片与 JSONRPC 端点注册进 Nacos AI Registry，供 webagent 的 a2a_delegate 动态发现。
 * 本类只管 Spring 生命周期开关：客户端创建交给 NacosClientFactory，
 * 卡片转换与注册/注销交给 NacosAgentRegistrar。
 * 卡片内容不在本类维护：直接取自 A2aServerConfig.agentCard，登记名与端点也由卡片推出。
 * NACOS_SERVER_ADDR 留空 = 不注册，本地卡片端点不受影响。
 */
@Slf4j
@Component
public class NacosRegistry implements ApplicationRunner {

    private final NacosRegistryProperties properties;
    /** 服务地址留空时不创建客户端，保持本地直连模式。 */
    private final NacosAgentRegistrar registrar;

    public NacosRegistry(NacosRegistryProperties properties, AgentCard a2aCard) {
        this.properties = properties;
        if (!properties.enabled()) {
            this.registrar = null;
            return;
        }
        this.registrar = new NacosAgentRegistrar(NacosClientFactory.createAiService(properties), a2aCard);
    }

    @Override
    public void run(@NonNull ApplicationArguments args) {
        if (registrar == null) {
            log.info("NACOS_SERVER_ADDR 未配置，跳过 Nacos 注册，保持本地直连模式");
            return;
        }
        registrar.register(properties.namespace());
    }

    @PreDestroy
    public void shutdown() {
        if (registrar != null) {
            registrar.deregisterAndClose();
        }
    }
}
