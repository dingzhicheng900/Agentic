package com.dzc.a2aagents.spi;

import java.util.function.Consumer;

/**
 * 协议基座调用 Agent 业务层的唯一入口。
 *
 * <p>阻塞调用返回完整回答正文；流式调用按 {@link AgentChunk} 推送思考与正文增量。
 * 业务层失败时抛出 {@link AgentException}，由协议层映射为受控错误。
 */
public interface AgentStreamHandler {

    /**
     * 阻塞调用：等模型与工具循环完成后返回回答正文。
     *
     * @param userInput 用户输入
     * @return 回答正文，非空
     */
    String answer(String userInput);

    /**
     * 流式调用：把思考与正文增量交给 {@code consumer}，每个通道最后一块的 {@code last} 为 true。
     *
     * @param userInput 用户输入
     * @param consumer  增量消费者
     */
    void stream(String userInput, Consumer<AgentChunk> consumer);
}
