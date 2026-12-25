package com.dzc.expressagent.config;

import com.dzc.expressagent.a2a.ExpressAgentExecutor;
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
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A2A 1.0 服务端装配：卡片、任务存储、事件总线与 JSONRPC 处理器。 */
@Configuration
public class A2aServerConfig {

    /** 对外公布的接口地址，需与总控配置的 WEBAGENT_EXPRESS_A2A_URL 指向同一端点。 */
    @Value("${expressagent.public-url:http://127.0.0.1:18083/a2a}")
    private String publicUrl;

    /** 卡片内容的唯一定义：协议发现与 Nacos 登记都用这一张，Nacos 卡片由它机械转换而来。 */
    @Bean
    public AgentCard agentCard() {
        return buildAgentCard(publicUrl);
    }

    /** 按对外接口地址构造协议卡片；公开供契约测试复用同一份定义，不在测试里另抄一份内容。 */
    public static AgentCard buildAgentCard(String publicUrl) {
        return AgentCard.builder()
                .name("express-agent")
                .description("查询快递轨迹的示例智能体：接收快递单号查询，播报承运方与最新轨迹。")
                .version("1.0.0")
                .capabilities(AgentCapabilities.builder()
                        .streaming(true)
                        .pushNotifications(false)
                        .extendedAgentCard(false)
                        .build())
                .defaultInputModes(List.of("text/plain"))
                .defaultOutputModes(List.of("text/plain"))
                .skills(List.of(AgentSkill.builder()
                        .id("query_express")
                        .name("查询快递轨迹")
                        .description("按快递单号播报承运方、当前状态与最近节点。")
                        .tags(List.of("express", "快递", "轨迹"))
                        .examples(List.of("SF1234567890 到哪了？", "帮我查下 YTO9876543210"))
                        .build()))
                // A2A 1.0 协议声明：只支持 JSONRPC，接口地址取自配置
                .supportedInterfaces(List.of(new AgentInterface("JSONRPC", publicUrl, null, "1.0")))
                .build();
    }

    /** SDK 默认 fail-closed；本服务是本机匿名演示，配置提供方里显式改 fail-open。 */
    @Bean
    public A2AConfigProvider a2aConfigProvider() {
        return new ExpressAgentConfigProvider();
    }

    /** A2A 执行与事件消费共用虚拟线程池；容器关闭时一并释放。 */
    @Bean(destroyMethod = "close")
    public ExecutorService a2aExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    /** 内存任务存储与事件总线：首版单轮查询，无需持久化；构造器会自启动事件总线。 */
    @Bean
    public DefaultRequestHandler requestHandler(ExpressAgentExecutor executor, ExecutorService a2aExecutor) {
        var taskStore = new InMemoryTaskStore();
        var bus = new MainEventBus();
        var queueManager = new InMemoryQueueManager(taskStore, bus);
        // 卡片声明不支持推送，但事件处理器对每个流式事件都会调 pushSender，传 null 会在异步线程空指针
        var processor = new MainEventBusProcessor(bus, taskStore, PushNotificationSender.NOOP, queueManager);
        return DefaultRequestHandler.builder()
                .agentExecutor(executor)
                .taskStore(taskStore)
                .queueManager(queueManager)
                .mainEventBusProcessor(processor)
                .executor(a2aExecutor)
                .eventConsumerExecutor(a2aExecutor)
                // LLM 工具循环可能数十秒，给足完成等待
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
