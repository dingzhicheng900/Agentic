package com.dzc.a2a.nacos.config;

import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.ai.AiFactory;
import com.alibaba.nacos.api.ai.AiService;
import com.alibaba.nacos.api.exception.NacosException;
import org.springframework.util.StringUtils;

import java.util.Properties;

/** Nacos 注册/发现客户端工厂：把 NacosRegistryProperties 翻译成 AiService，无实例状态。 */
public final class NacosClientFactory {

    private static final String GRPC_PORT_OFFSET = "nacos.server.grpc.port.offset";

    private NacosClientFactory() {
    }

    /** 创建 AiService；服务地址与默认值由 NacosRegistryProperties 归一化保证非空。 */
    public static AiService createAiService(NacosRegistryProperties properties) {
        Properties client = new Properties();
        client.setProperty(PropertyKeyConst.SERVER_ADDR, properties.serverAddr());
        client.setProperty(GRPC_PORT_OFFSET, properties.grpcPortOffset());
        if (StringUtils.hasText(properties.namespace())) {
            client.setProperty(PropertyKeyConst.NAMESPACE, properties.namespace());
        }
        client.setProperty(PropertyKeyConst.USERNAME, properties.username());
        if (StringUtils.hasText(properties.password())) {
            client.setProperty(PropertyKeyConst.PASSWORD, properties.password());
        }
        try {
            return AiFactory.createAiService(client);
        } catch (NacosException exception) {
            throw new IllegalStateException(
                    "创建 Nacos 客户端失败，NACOS_SERVER_ADDR=" + properties.serverAddr(), exception);
        }
    }
}
