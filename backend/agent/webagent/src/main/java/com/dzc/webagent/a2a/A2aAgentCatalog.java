package com.dzc.webagent.a2a;

import org.a2aproject.sdk.spec.AgentCard;

import java.util.Map;

/** 远端 A2A 智能体目录：a2a_delegate 按它选目标，名单中间件按它渲染 system prompt。 */
public interface A2aAgentCatalog {

    /**
     * 当前可用名单快照：key 是登记名（Nacos agentName），value 是已过筛的官方 SDK 卡片。
     * 只保留协议 1.0.x、JSONRPC 绑定、接口地址过 https/回环白名单的智能体。
     * 读取可能触发一次按 TTL 的同步刷新（失败沿用旧快照）；尚无快照且刷新失败时抛运行时异常。
     */
    Map<String, AgentCard> snapshot();
}
