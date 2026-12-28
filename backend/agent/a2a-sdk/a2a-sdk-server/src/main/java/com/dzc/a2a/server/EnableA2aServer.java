package com.dzc.a2a.server;

import com.dzc.a2a.server.config.A2aServerConfiguration;
import org.springframework.context.annotation.Import;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 启用 A2A 1.0 服务端装配：业务模块需提供 {@code AgentCard} 与 {@code AgentStreamHandler} 两个 Bean，
 * JSON-RPC/SSE 端点与执行器由 SDK 装配。
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Import(A2aServerConfiguration.class)
public @interface EnableA2aServer {
}
