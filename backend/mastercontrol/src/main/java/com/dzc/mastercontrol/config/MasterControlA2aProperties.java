package com.dzc.mastercontrol.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 总控委派的三个远端 A2A Agent 配置，按登记名查找协议版本与基础地址。 */
@ConfigurationProperties(prefix = "mastercontrol.a2a")
public record MasterControlA2aProperties(Agents agents) {

    public record Agents(AgentEndpoint order, AgentEndpoint express, AgentEndpoint meetingRoom) {
    }

    public record AgentEndpoint(String protocol, String baseUrl) {
    }
}
