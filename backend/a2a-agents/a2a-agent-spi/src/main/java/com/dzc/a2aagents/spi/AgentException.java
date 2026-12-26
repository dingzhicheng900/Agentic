package com.dzc.a2aagents.spi;

/**
 * Agent 业务层可预期的失败，消息直接面向调用方，不暴露底层异常细节。
 */
public class AgentException extends RuntimeException {

    public AgentException(String message) {
        super(message);
    }

    public AgentException(String message, Throwable cause) {
        super(message, cause);
    }
}
