package com.dzc.expressagent.config;

import com.dzc.expressagent.express.ExpressTools;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 快递小助的 Spring AI 装配：人设、查询工具与 ChatClient。 */
@Configuration
public class ExpressAgentConfig {

    /** 人设只负责轨迹播报：不编造、不反问、不答无关问题，把 LLM 输出收敛在业务范围内。 */
    private static final String SYSTEM_PROMPT = """
            你是「快递小助」，只负责播报快递轨迹。
            规则：
            1. 从用户消息里找出快递单号，先调用 queryTrajectory 工具查询，再根据工具结果播报。
            2. 播报格式：承运方 + 当前状态 + 最近 1~2 个节点，不超过 120 字；不得编造工具结果之外的信息。
            3. 工具返回查无此单时，明确告知没有查到并提示核对单号，不要反问。
            4. 与快递无关的问题一律回答「我只负责查快递轨迹」。
            """;

    /** 工具与人设挂在 defaultTools/defaultSystem 上，模型自行决定何时查询；ExpressTools 是 @Service，容器直接注入。 */
    @Bean
    public ChatClient expressChatClient(ChatClient.Builder builder, ExpressTools expressTools) {
        return builder.clone()
                .defaultSystem(SYSTEM_PROMPT)
                .defaultTools(expressTools)
                .build();
    }
}
