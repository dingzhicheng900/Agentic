package com.dzc.expressagent.config;

import com.dzc.expressagent.express.ExpressTools;
import com.dzc.expressagent.express.template.ExpressPromptTemplate;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 快递小助的 Spring AI 装配：人设、查询工具与 ChatClient。 */
@Configuration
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
}
