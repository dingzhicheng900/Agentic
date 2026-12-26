package com.dzc.a2aagents.meetingroom.config;

import com.dzc.a2aagents.spi.AgentCardInfo;
import com.dzc.a2aagents.spi.ProtocolVersions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/** 会议室 Agent 的卡片业务信息与协议配置校验。 */
@Configuration(proxyBeanMethods = false)
public class AgentConfig {

    public AgentConfig(@Value("${a2a.protocol}") String protocol) {
        ProtocolVersions.requireSupported(protocol);
    }

    @Bean
    public AgentCardInfo agentCardInfo() {
        return new AgentCardInfo(
                "meeting-room-agent",
                "查询会议室的示例智能体：按参会人数推荐可用会议室。",
                "1.0.0",
                "query_meeting_room",
                "查询会议室",
                "按参会人数查询可用会议室及容量。",
                List.of("meeting-room", "会议室"),
                List.of("10 人能用哪个会议室？", "6 个人开会推荐哪间会议室"));
    }
}
