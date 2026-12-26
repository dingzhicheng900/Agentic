package com.dzc.a2aagents.protocol025;

import com.dzc.a2aagents.spi.AgentCardInfo;
import com.dzc.a2aagents.spi.AgentStreamHandler;
import io.a2a.http.JdkA2AHttpClient;
import io.a2a.server.events.InMemoryQueueManager;
import io.a2a.server.requesthandlers.DefaultRequestHandler;
import io.a2a.server.requesthandlers.JSONRPCHandler;
import io.a2a.server.tasks.BasePushNotificationSender;
import io.a2a.server.tasks.InMemoryPushNotificationConfigStore;
import io.a2a.server.tasks.InMemoryTaskStore;
import io.a2a.spec.AgentCapabilities;
import io.a2a.spec.AgentCard;
import io.a2a.spec.AgentSkill;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A2A 0.2.5 协议基座装配：手动构造 SDK 处理器与内存存储，不依赖 Quarkus CDI。 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "a2a", name = "protocol", havingValue = "0.2.5")
public class A2a025Configuration {

    @Bean
    public AgentCard a2aAgentCard(AgentCardInfo info, @Value("${a2a.public-url}") String publicUrl) {
        return new AgentCard.Builder()
                .name(info.name())
                .description(info.description())
                .version(info.version())
                .url(publicUrl)
                .preferredTransport("JSONRPC")
                .protocolVersion("0.2.5")
                .capabilities(new AgentCapabilities.Builder()
                        .streaming(true)
                        .pushNotifications(false)
                        .stateTransitionHistory(false)
                        .build())
                .defaultInputModes(List.of("text/plain"))
                .defaultOutputModes(List.of("text/plain"))
                .skills(List.of(new AgentSkill.Builder()
                        .id(info.skillId())
                        .name(info.skillName())
                        .description(info.skillDescription())
                        .tags(info.tags())
                        .examples(info.examples())
                        .build()))
                .build();
    }

    @Bean(destroyMethod = "close")
    public ExecutorService a2aExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    @Bean
    public A2a025Executor a2a025Executor(AgentStreamHandler streamHandler) {
        return new A2a025Executor(streamHandler);
    }

    @Bean
    public DefaultRequestHandler requestHandler(A2a025Executor executor, ExecutorService a2aExecutor) {
        InMemoryTaskStore taskStore = new InMemoryTaskStore();
        InMemoryQueueManager queueManager = new InMemoryQueueManager();
        InMemoryPushNotificationConfigStore pushConfigStore = new InMemoryPushNotificationConfigStore();
        BasePushNotificationSender pushSender = new BasePushNotificationSender(pushConfigStore, new JdkA2AHttpClient());
        return new DefaultRequestHandler(executor, taskStore, queueManager, pushConfigStore, pushSender, a2aExecutor);
    }

    @Bean
    public JSONRPCHandler jsonRpcHandler(AgentCard agentCard, DefaultRequestHandler requestHandler) {
        return new JSONRPCHandler(agentCard, requestHandler);
    }
}
