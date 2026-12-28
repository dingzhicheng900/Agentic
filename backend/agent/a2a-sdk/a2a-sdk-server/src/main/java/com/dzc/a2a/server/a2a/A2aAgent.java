package com.dzc.a2a.server.a2a;

import com.dzc.a2a.core.AgentStreamHandler;
import org.a2aproject.sdk.spec.AgentCard;

import java.util.Objects;

/**
 * 一个 A2A Agent 的注册项：协议卡片与业务处理器的绑定。
 * 多卡片模式下业务模块为每个 Agent 声明一个本类型 Bean，路由路径取卡片名。
 */
public record A2aAgent(AgentCard card, AgentStreamHandler handler) {

    public A2aAgent {
        Objects.requireNonNull(card, "card 不能为空");
        Objects.requireNonNull(handler, "handler 不能为空");
    }
}
