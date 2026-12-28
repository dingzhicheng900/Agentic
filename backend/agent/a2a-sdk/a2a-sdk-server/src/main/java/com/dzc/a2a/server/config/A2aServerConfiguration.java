package com.dzc.a2a.server.config;

import com.dzc.a2a.core.AgentStreamHandler;
import com.dzc.a2a.server.a2a.A2aController;
import com.dzc.a2a.server.a2a.A2aExecutor;
import org.a2aproject.sdk.server.config.A2AConfigProvider;
import org.a2aproject.sdk.server.events.InMemoryQueueManager;
import org.a2aproject.sdk.server.events.MainEventBus;
import org.a2aproject.sdk.server.events.MainEventBusProcessor;
import org.a2aproject.sdk.server.requesthandlers.DefaultRequestHandler;
import org.a2aproject.sdk.server.tasks.InMemoryTaskStore;
import org.a2aproject.sdk.server.tasks.PushNotificationSender;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.transport.jsonrpc.handler.JSONRPCHandler;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A2A 1.0 服务端装配：任务存储、事件总线、执行器与 JSONRPC 处理器。 */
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

    @Bean
    public A2aExecutor a2aAgentExecutor(AgentStreamHandler streamHandler) {
        return new A2aExecutor(streamHandler);
    }

    /** 内存任务存储与事件总线：首版单轮查询，无需持久化；构造器会自启动事件总线。 */
    @Bean
    public DefaultRequestHandler requestHandler(A2aExecutor a2aAgentExecutor,
            ExecutorService a2aExecutorService, A2aServerProperties properties) {
        InMemoryTaskStore taskStore = new InMemoryTaskStore();
        MainEventBus bus = new MainEventBus();
        InMemoryQueueManager queueManager = new InMemoryQueueManager(taskStore, bus);
        // 卡片声明不支持推送，但事件处理器对每个流式事件都会调 pushSender，传 null 会在异步线程空指针
        MainEventBusProcessor processor = new MainEventBusProcessor(
                bus, taskStore, PushNotificationSender.NOOP, queueManager);
        return DefaultRequestHandler.builder()
                .agentExecutor(a2aAgentExecutor)
                .taskStore(taskStore)
                .queueManager(queueManager)
                .mainEventBusProcessor(processor)
                .executor(a2aExecutorService)
                .eventConsumerExecutor(a2aExecutorService)
                .agentCompletionTimeoutSeconds(properties.agentCompletionTimeoutSeconds())
                .consumptionCompletionTimeoutSeconds(properties.consumptionCompletionTimeoutSeconds())
                .build();
    }

    @Bean
    public JSONRPCHandler jsonRpcHandler(AgentCard agentCard, DefaultRequestHandler requestHandler,
            ExecutorService a2aExecutorService) {
        return new JSONRPCHandler(agentCard, requestHandler, a2aExecutorService);
    }

    @Bean
    public A2aController a2aController(JSONRPCHandler handler, AgentCard agentCard) {
        return new A2aController(handler, agentCard);
    }
}
