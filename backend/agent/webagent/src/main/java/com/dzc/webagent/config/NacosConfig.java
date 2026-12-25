package com.dzc.webagent.config;

import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.ai.AiFactory;
import com.alibaba.nacos.api.ai.AiService;
import com.alibaba.nacos.api.exception.NacosException;
import com.dzc.webagent.a2a.NacosA2aAgentCatalog;
import io.github.cdimascio.dotenv.Dotenv;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Properties;

/**
 * Nacos AI Registry 装配：a2a_delegate 的远端智能体名单目录。
 * 灰度开关 = NACOS_SERVER_ADDR：留空时目录以未启用模式空转，委派工具与名单中间件一并不注册。
 */
@Configuration(proxyBeanMethods = false)
public class NacosConfig {

    @Bean(destroyMethod = "close")
    public NacosA2aAgentCatalog a2aAgentCatalog(Dotenv dotenv) {
        if (!AppEnv.notBlank(dotenv.get("NACOS_SERVER_ADDR"))) {
            return new NacosA2aAgentCatalog(null, "");
        }
        Properties properties = new Properties();
        properties.setProperty(PropertyKeyConst.SERVER_ADDR, dotenv.get("NACOS_SERVER_ADDR"));
        // Nacos 3.x gRPC 端口偏移，容器映射场景与 agent/a2a 总控同默认值
        properties.setProperty("nacos.server.grpc.port.offset",
                AppEnv.firstNonBlank(dotenv.get("NACOS_GRPC_PORT_OFFSET"), "1000"));
        // NACOS_NAMESPACE 留空 = public 默认命名空间（命名空间 ID 为空串）
        String namespace = dotenv.get("NACOS_NAMESPACE");
        if (AppEnv.notBlank(namespace)) {
            properties.setProperty(PropertyKeyConst.NAMESPACE, namespace);
        }
        properties.setProperty(PropertyKeyConst.USERNAME,
                AppEnv.firstNonBlank(dotenv.get("NACOS_USERNAME"), "nacos"));
        String password = dotenv.get("NACOS_PASSWORD");
        if (AppEnv.notBlank(password)) {
            properties.setProperty(PropertyKeyConst.PASSWORD, password);
        }
        try {
            return new NacosA2aAgentCatalog(AiFactory.createAiService(properties), dotenv.get("NACOS_SERVER_ADDR"));
        } catch (NacosException exception) {
            throw new IllegalStateException("创建 Nacos 客户端失败，NACOS_SERVER_ADDR=" + dotenv.get("NACOS_SERVER_ADDR"),
                    exception);
        }
    }
}
