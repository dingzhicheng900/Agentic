package com.dzc.webagent.config;

import com.dzc.a2a.nacos.config.EnableNacosA2aDiscovery;
import org.springframework.context.annotation.Configuration;

/**
 * Nacos AI Registry 装配：a2a_delegate 的远端智能体名单目录由 a2a-sdk-nacos 创建。
 * 灰度开关 = NACOS_SERVER_ADDR：留空时目录以未启用模式空转，委派工具与名单中间件一并不注册。
 */
@Configuration(proxyBeanMethods = false)
@EnableNacosA2aDiscovery
public class NacosConfig {
}
