package com.dzc.expressagent.config;

import com.dzc.a2a.nacos.config.EnableNacosA2aRegistry;
import com.dzc.a2a.server.EnableA2aServer;
import com.dzc.a2a.server.a2a.A2aAgent;
import com.dzc.expressagent.express.ExpressAgentHandler;
import com.dzc.expressagent.express.ExpressTools;
import com.dzc.expressagent.express.template.ExpressPromptTemplate;
import org.a2aproject.sdk.spec.AgentCapabilities;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.a2aproject.sdk.spec.AgentSkill;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/** 快递小助的 Spring AI 装配：人设、查询工具、ChatClient 与协议卡片。 */
@Configuration
@EnableA2aServer
@EnableNacosA2aRegistry
public class ExpressAgentConfig {

    /** 人设资源路径；人设只负责轨迹播报：不编造、不反问、不答无关问题，把 LLM 输出收敛在业务范围内。 */
    private static final String SYSTEM_PROMPT_PATH = "prompts/express-agent-system.md";

    /** 工具与人设挂在 defaultTools/defaultSystem 上，模型自行决定何时查询；ExpressTools 是 @Service，容器直接注入。 */
    @Bean
    public ChatClient expressChatClient(ChatClient.Builder builder, ExpressTools expressTools) {
        return builder.clone()
                .defaultSystem(ExpressPromptTemplate.systemPrompt(SYSTEM_PROMPT_PATH))
                .defaultTools(expressTools)
                .build();
    }

    /** 卡片内容的唯一定义：协议发现与 Nacos 登记都用这一张，Nacos 卡片由它机械转换而来。 */
    @Bean
    public AgentCard expressAgentCard(@Value("${a2a.public-url}") String publicUrl) {
        return buildAgentCard(publicUrl);
    }

    /** 绑定卡片与业务处理器；A2A 服务端按卡片名 express-agent 暴露 /agents/express-agent 端点。 */
    @Bean
    public A2aAgent expressA2aAgent(AgentCard expressAgentCard, ExpressAgentHandler expressAgentHandler) {
        return new A2aAgent(expressAgentCard, expressAgentHandler);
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
}
