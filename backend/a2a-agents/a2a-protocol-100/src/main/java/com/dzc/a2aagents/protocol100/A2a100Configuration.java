package com.dzc.a2aagents.protocol100;

import com.dzc.a2aagents.spi.AgentCardInfo;
import com.dzc.a2aagents.spi.AgentStreamHandler;
import org.a2aproject.sdk.server.config.A2AConfigProvider;
import org.a2aproject.sdk.server.events.InMemoryQueueManager;
import org.a2aproject.sdk.server.events.MainEventBus;
import org.a2aproject.sdk.server.events.MainEventBusProcessor;
import org.a2aproject.sdk.server.requesthandlers.DefaultRequestHandler;
import org.a2aproject.sdk.server.tasks.InMemoryTaskStore;
import org.a2aproject.sdk.server.tasks.PushNotificationSender;
import org.a2aproject.sdk.spec.AgentCapabilities;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.a2aproject.sdk.spec.AgentSkill;
import org.a2aproject.sdk.transport.jsonrpc.handler.JSONRPCHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A2A 1.0 协议基座装配：卡片、任务存储、事件总线与 JSONRPC 处理器。 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "a2a", name = "protocol", havingValue = "1.0")
public class A2a100Configuration {

    @Bean
    public AgentCard a2aAgentCard(AgentCardInfo info, @Value("${a2a.public-url}") String publicUrl) {
        return AgentCard.builder()
                .name(info.name())
                .description(info.description())
                .version(info.version())
                .capabilities(AgentCapabilities.builder()
                        .streaming(true)
                        .pushNotifications(false)
                        .extendedAgentCard(false)
                        .build())
                .defaultInputModes(List.of("text/plain"))
                .defaultOutputModes(List.of("text/plain"))
                .skills(List.of(AgentSkill.builder()
                        .id(info.skillId())
                        .name(info.skillName())
                        .description(info.skillDescription())
                        .tags(info.tags())
                        .examples(info.examples())
                        .build()))
                .supportedInterfaces(List.of(new AgentInterface("JSONRPC", publicUrl, null, "1.0")))
                .build();
    }

    @Bean
    public A2AConfigProvider a2aConfigProvider() {
        return new A2a100ConfigProvider();
    }

    @Bean(destroyMethod = "close")
    public ExecutorService a2aExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    @Bean
    public A2a100Executor a2a100Executor(AgentStreamHandler streamHandler) {
        return new A2a100Executor(streamHandler);
    }

    @Bean
    public DefaultRequestHandler requestHandler(A2a100Executor executor, ExecutorService a2aExecutor) {
        InMemoryTaskStore taskStore = new InMemoryTaskStore();
        MainEventBus bus = new MainEventBus();
        InMemoryQueueManager queueManager = new InMemoryQueueManager(taskStore, bus);
        MainEventBusProcessor processor = new MainEventBusProcessor(bus, taskStore, PushNotificationSender.NOOP,
                queueManager);
        return DefaultRequestHandler.builder()
                .agentExecutor(executor)
                .taskStore(taskStore)
                .queueManager(queueManager)
                .mainEventBusProcessor(processor)
                .executor(a2aExecutor)
                .eventConsumerExecutor(a2aExecutor)
                .agentCompletionTimeoutSeconds(120)
                .consumptionCompletionTimeoutSeconds(120)
                .build();
    }

    @Bean
    public JSONRPCHandler jsonRpcHandler(AgentCard agentCard, DefaultRequestHandler requestHandler,
            ExecutorService a2aExecutor) {
        return new JSONRPCHandler(agentCard, requestHandler, a2aExecutor);
    }
}
