package com.dzc.a2a.nacos.registry;

import com.dzc.a2a.nacos.config.NacosClientFactory;
import com.dzc.a2a.nacos.config.NacosRegistryProperties;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.a2aproject.sdk.spec.AgentCard;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;

import java.util.List;

/**
 * 启动时把卡片与 JSONRPC 端点注册进 Nacos AI Registry，供调用方动态发现。
 * 支持同一应用注册多张卡片：启动逐张注册、停机逐张注销。
 * 本类只管 Spring 生命周期开关：客户端创建交给 NacosClientFactory，
 * 卡片转换与注册/注销交给 NacosAgentRegistrar。
 * NACOS_SERVER_ADDR 留空 = 不注册，本地卡片端点不受影响。
 */
@Slf4j
public class NacosRegistry implements ApplicationRunner {

    private final NacosRegistryProperties properties;
    /** 服务地址留空时不创建客户端，保持本地直连模式。 */
    private final NacosAgentRegistrar registrar;

    public NacosRegistry(NacosRegistryProperties properties, List<AgentCard> a2aCards) {
        this.properties = properties;
        if (!properties.enabled()) {
            this.registrar = null;
            return;
        }
        this.registrar = new NacosAgentRegistrar(NacosClientFactory.createAiService(properties), a2aCards);
    }

    @Override
    public void run(ApplicationArguments args) {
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
