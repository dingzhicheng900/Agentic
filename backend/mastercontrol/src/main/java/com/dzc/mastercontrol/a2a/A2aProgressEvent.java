package com.dzc.mastercontrol.a2a;

import org.springframework.ai.agent.AgentEvent;

/** 远端 Agent 进度事件，由 A2aDelegateTool 发布到当前运行的事件流，供 SSE 接口透传。 */
public record A2aProgressEvent(String path, String agent, String channel, String delta) implements AgentEvent {
}
