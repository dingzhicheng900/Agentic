package com.dzc.webagent.chat;

import com.dzc.webagent.entity.MessageBlock;
import io.agentscope.core.agui.event.AguiEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 一次运行一个实例的纯观察者：按事件到达顺序记下本轮的块序列（思考 / 正文 / 工具调用），不做任何 flux 变换，
 * 由 ChatService 的 doOnNext 喂事件（事件串行到达）。与它无关的事件类型直接忽略。
 * 思考块、正文块按 AG-UI messageId 各占一块，增量追加进同一块（没有 Start 只有增量时懒建）；
 * 工具调用每个一块、只记 toolCallId（参数 / 结果 / 起止时间在 ToolCallRecorder）。
 * 一轮回复在界面上是「多条助手消息 × 有序部件」：块与块的先后决定回放时的消息拆分与过程区排布，
 * 平铺的 content / thinking / tool_calls 还原不出来。
 */
public class TurnBlockRecorder {

    /** 块类型：与 schema.sql 的 kind、前端 MessageBlock.kind 三方一致 */
    public static final String REASONING = "reasoning";
    public static final String TEXT = "text";
    public static final String TOOL = "tool";

    /** 正文块按 messageId 索引；思考块另存一份——两类 id 空间互不相干，撞名也各是各的块 */
    private final List<Block> blocks = new ArrayList<>();
    private final Map<String, Block> textById = new HashMap<>();
    private final Map<String, Block> reasoningById = new HashMap<>();

    public synchronized void observe(AguiEvent event) {
        if (event instanceof AguiEvent.TextMessageStart e) {
            textBlock(e.messageId());
        } else if (event instanceof AguiEvent.TextMessageContent e) {
            textBlock(e.messageId()).text.append(e.delta());
        } else if (event instanceof AguiEvent.ReasoningMessageStart e) {
            startReasoning(e.messageId(), e.timestamp());
        } else if (event instanceof AguiEvent.ReasoningMessageContent e) {
            // 首个思考增量到达即思考开始（与 messages.thinking_started_at 同一口径）
            startReasoning(e.messageId(), e.timestamp()).text.append(e.delta());
        } else if (event instanceof AguiEvent.ReasoningMessageEnd e) {
            endReasoning(e.messageId(), e.timestamp());
        } else if (event instanceof AguiEvent.ReasoningEnd e) {
            endReasoning(e.messageId(), e.timestamp());
        } else if (event instanceof AguiEvent.ToolCallStart e) {
            Block block = new Block(TOOL);
            block.toolCallId = e.toolCallId();
            blocks.add(block);
        }
    }

    /**
     * 本轮块序列（按出现顺序）：id 与 messageId 留空，由落库方回填。
     * 空的思考块不落（实时也不渲染）；正文块即使全是空白也落——它不渲染，但在实时视图里
     * 照样另起一条助手消息，回放要靠它还原消息分界。
     */
    public synchronized List<MessageBlock> blocks() {
        List<MessageBlock> snapshot = new ArrayList<>(blocks.size());
        for (Block block : blocks) {
            if (REASONING.equals(block.kind) && block.text.isEmpty()) {
                continue;
            }
            MessageBlock entity = new MessageBlock();
            entity.setSeq(snapshot.size());
            entity.setKind(block.kind);
            entity.setText(block.text.isEmpty() ? null : block.text.toString());
            entity.setStartedAt(block.startedAt);
            entity.setEndedAt(block.endedAt);
            entity.setToolCallId(block.toolCallId);
            snapshot.add(entity);
        }
        return snapshot;
    }

    private Block textBlock(String messageId) {
        return textById.computeIfAbsent(messageId, id -> create(TEXT));
    }

    private Block startReasoning(String messageId, Long timestamp) {
        Block block = reasoningById.computeIfAbsent(messageId, id -> create(REASONING));
        if (block.startedAt == null) {
            block.startedAt = timestamp(timestamp);
        }
        return block;
    }

    private void endReasoning(String messageId, Long timestamp) {
        Block block = reasoningById.get(messageId);
        if (block != null && block.endedAt == null) {
            block.endedAt = timestamp(timestamp);
        }
    }

    private Block create(String kind) {
        Block block = new Block(kind);
        blocks.add(block);
        return block;
    }

    /** 事件时间戳兜底当前时刻：适配器一般都填毫秒，判空以防万一 */
    private static long timestamp(Long ts) {
        return ts != null ? ts : System.currentTimeMillis();
    }

    /** 一个块的累积态；observe 与 blocks() 都在 synchronized 边界内访问 */
    private static final class Block {
        final String kind;
        final StringBuilder text = new StringBuilder();
        Long startedAt;
        Long endedAt;
        String toolCallId;

        Block(String kind) {
            this.kind = kind;
        }
    }
}
