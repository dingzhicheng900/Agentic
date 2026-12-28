package com.dzc.a2a.server.a2a;

import com.dzc.a2a.core.AgentStreamHandler;
import com.dzc.a2a.server.config.A2aServerProperties;
import org.a2aproject.sdk.server.events.InMemoryQueueManager;
import org.a2aproject.sdk.server.events.MainEventBus;
import org.a2aproject.sdk.server.events.MainEventBusProcessor;
import org.a2aproject.sdk.server.requesthandlers.DefaultRequestHandler;
import org.a2aproject.sdk.server.tasks.InMemoryTaskStore;
import org.a2aproject.sdk.server.tasks.PushNotificationSender;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.transport.jsonrpc.handler.JSONRPCHandler;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.regex.Pattern;

/**
 * A2A Agent 运行时注册表：一个应用可同时暴露多个 Agent，每个 Agent 拥有独立的
 * 执行器、任务存储与 JSONRPC 处理器，并按卡片名路由到 /agents/{name}/ 前缀。
 */
public class A2aAgentRegistry {

    /** 卡片名直接作为 URL 路径段，限制为 URL 安全字符避免路由歧义。 */
    private static final Pattern AGENT_ID_PATTERN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*");

    private final Map<String, AgentRuntime> agents;

    private A2aAgentRegistry(Map<String, AgentRuntime> agents) {
        this.agents = Map.copyOf(agents);
    }

    /** 多卡片模式：每个 A2aAgent 暴露在 /agents/{卡片名} 下，卡片名必须唯一且 URL 安全。 */
    public static A2aAgentRegistry multi(List<A2aAgent> definitions,
            A2aServerProperties properties, ExecutorService executorService) {
        if (definitions == null || definitions.isEmpty()) {
            throw new IllegalArgumentException("至少需要一个 A2aAgent");
        }
        Map<String, AgentRuntime> agents = new LinkedHashMap<>();
        for (A2aAgent definition : definitions) {
            String name = definition.card().name();
            if (!StringUtils.hasText(name) || !AGENT_ID_PATTERN.matcher(name).matches()) {
                throw new IllegalArgumentException("卡片名不能作为 URL 路径段，需匹配 "
                        + AGENT_ID_PATTERN.pattern() + "：" + name);
            }
            if (agents.putIfAbsent(name, createRuntime(definition.card(), definition.handler(),
                    properties, executorService)) != null) {
                throw new IllegalArgumentException("卡片名重复：" + name);
            }
        }
        return new A2aAgentRegistry(agents);
    }

    /** 按卡片名查找 Agent 运行时；不存在返回空。 */
    public Optional<AgentRuntime> resolve(String agentId) {
        return agentId == null ? Optional.empty() : Optional.ofNullable(agents.get(agentId));
    }

    /** 每个 Agent 独立的 SDK 运行时：卡片、处理器与协议执行设施一一对应。 */
    public record AgentRuntime(AgentCard card, JSONRPCHandler handler) {
    }

    /** 为单个 Agent 构建完整的 SDK 服务端运行时，任务存储与事件总线彼此隔离。 */
    private static AgentRuntime createRuntime(AgentCard card, AgentStreamHandler streamHandler,
            A2aServerProperties properties, ExecutorService executorService) {
        A2aExecutor agentExecutor = new A2aExecutor(streamHandler);
        InMemoryTaskStore taskStore = new InMemoryTaskStore();
        MainEventBus bus = new MainEventBus();
        InMemoryQueueManager queueManager = new InMemoryQueueManager(taskStore, bus);
        // 卡片声明不支持推送，但事件处理器对每个流式事件都会调 pushSender，传 null 会在异步线程空指针
        MainEventBusProcessor processor = new MainEventBusProcessor(
                bus, taskStore, PushNotificationSender.NOOP, queueManager);
        DefaultRequestHandler requestHandler = DefaultRequestHandler.builder()
                .agentExecutor(agentExecutor)
                .taskStore(taskStore)
                .queueManager(queueManager)
                .mainEventBusProcessor(processor)
                .executor(executorService)
                .eventConsumerExecutor(executorService)
                .authorizationRequired(properties.authorizationRequired())
                .agentCompletionTimeoutSeconds(properties.agentCompletionTimeoutSeconds())
                .consumptionCompletionTimeoutSeconds(properties.consumptionCompletionTimeoutSeconds())
                .build();
        return new AgentRuntime(card, new JSONRPCHandler(card, requestHandler, executorService));
    }
}
