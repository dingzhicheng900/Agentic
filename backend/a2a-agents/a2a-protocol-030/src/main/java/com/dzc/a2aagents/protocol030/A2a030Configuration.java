package com.dzc.a2aagents.protocol030;

import com.dzc.a2aagents.spi.AgentCardInfo;
import com.dzc.a2aagents.spi.AgentStreamHandler;
import org.a2aproject.sdk.compat03.conversion.Convert_v0_3_To10RequestHandler;
import org.a2aproject.sdk.compat03.spec.AgentCapabilities_v0_3;
import org.a2aproject.sdk.compat03.spec.AgentCard_v0_3;
import org.a2aproject.sdk.compat03.spec.AgentSkill_v0_3;
import org.a2aproject.sdk.compat03.transport.jsonrpc.handler.JSONRPCHandler_v0_3;
import org.a2aproject.sdk.server.config.A2AConfigProvider;
import org.a2aproject.sdk.server.events.InMemoryQueueManager;
import org.a2aproject.sdk.server.events.MainEventBus;
import org.a2aproject.sdk.server.events.MainEventBusProcessor;
import org.a2aproject.sdk.server.requesthandlers.DefaultRequestHandler;
import org.a2aproject.sdk.server.tasks.InMemoryTaskStore;
import org.a2aproject.sdk.server.tasks.PushNotificationSender;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A2A 0.3 协议基座装配：0.3 卡片 + 1.0 请求处理器 + compat 转换层。 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "a2a", name = "protocol", havingValue = "0.3")
public class A2a030Configuration {

    @Bean
    public AgentCard_v0_3 a2aAgentCardV03(AgentCardInfo info, @Value("${a2a.public-url}") String publicUrl) {
        return new AgentCard_v0_3.Builder()
                .name(info.name())
                .description(info.description())
                .version(info.version())
                .capabilities(new AgentCapabilities_v0_3.Builder()
                        .streaming(true)
                        .pushNotifications(false)
                        .build())
                .defaultInputModes(List.of("text/plain"))
                .defaultOutputModes(List.of("text/plain"))
                .skills(List.of(new AgentSkill_v0_3.Builder()
                        .id(info.skillId())
                        .name(info.skillName())
                        .description(info.skillDescription())
                        .tags(info.tags())
                        .examples(info.examples())
                        .build()))
                .url(publicUrl)
                .preferredTransport("JSONRPC")
                .protocolVersion("0.3.0")
                .build();
    }

    @Bean
    public A2AConfigProvider a2aConfigProvider() {
        return new A2a030ConfigProvider();
    }

    @Bean(destroyMethod = "close")
    public ExecutorService a2aExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    @Bean
    public A2a030Executor a2a030Executor(AgentStreamHandler streamHandler) {
        return new A2a030Executor(streamHandler);
    }

    @Bean
    public DefaultRequestHandler requestHandler(A2a030Executor executor, ExecutorService a2aExecutor) {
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
    public Convert_v0_3_To10RequestHandler convertHandler(DefaultRequestHandler requestHandler) {
        return new Convert_v0_3_To10RequestHandler(requestHandler);
    }

    @Bean
    public JSONRPCHandler_v0_3 jsonRpcHandler(AgentCard_v0_3 agentCard, ExecutorService a2aExecutor,
            Convert_v0_3_To10RequestHandler convertHandler) {
        return new JSONRPCHandler_v0_3(agentCard, a2aExecutor, convertHandler);
    }
}
