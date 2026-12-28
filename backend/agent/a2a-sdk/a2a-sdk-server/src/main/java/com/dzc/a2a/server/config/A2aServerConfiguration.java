package com.dzc.a2a.server.config;

import com.dzc.a2a.server.a2a.A2aAgent;
import com.dzc.a2a.server.a2a.A2aAgentRegistry;
import com.dzc.a2a.server.a2a.A2aController;
import org.a2aproject.sdk.server.config.A2AConfigProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A2A 1.0 服务端装配：按 Agent 构建任务存储、事件总线、执行器与 JSONRPC 处理器。 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(A2aServerProperties.class)
public class A2aServerConfiguration {

    /** SDK 默认 fail-closed；授权开关由配置决定，本机匿名演示默认 fail-open。 */
    @Bean
    public A2AConfigProvider a2aConfigProvider(A2aServerProperties properties) {
        return new A2aConfigProvider(properties.authorizationRequired());
    }

    /** A2A 执行与事件消费共用虚拟线程池；容器关闭时一并释放。 */
    @Bean(destroyMethod = "close")
    public ExecutorService a2aExecutorService() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    /** Agent 注册表：收集业务模块声明的全部 A2aAgent，为每个 Agent 装配独立运行时。 */
    @Bean
    public A2aAgentRegistry a2aAgentRegistry(ObjectProvider<A2aAgent> agents,
            A2aServerProperties properties,
            ExecutorService a2aExecutorService) {
        List<A2aAgent> definitions = agents.orderedStream().toList();
        if (definitions.isEmpty()) {
            throw new IllegalStateException("A2A 服务端至少需要一个 A2aAgent Bean");
        }
        return A2aAgentRegistry.multi(definitions, properties, a2aExecutorService);
    }

    @Bean
    public A2aController a2aController(A2aAgentRegistry registry) {
        return new A2aController(registry);
    }
}
