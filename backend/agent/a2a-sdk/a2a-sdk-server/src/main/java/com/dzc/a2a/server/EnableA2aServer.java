package com.dzc.a2a.server;

import com.dzc.a2a.server.config.A2aServerConfiguration;
import org.springframework.context.annotation.Import;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 启用 A2A 1.0 服务端装配：业务模块提供一个或多个 {@code A2aAgent} Bean，
 * 每个 Agent 绑定卡片与处理器，并按 /agents/{卡片名} 暴露端点。
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Import(A2aServerConfiguration.class)
public @interface EnableA2aServer {
}
