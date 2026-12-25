package com.dzc.webagent.chat;

import com.dzc.webagent.entity.ToolCall;
import io.agentscope.core.agui.event.AguiEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一次运行一个实例的纯观察者：只读 AG-UI 事件收集本轮工具调用过程，不做任何 flux 变换，
 * 由 ChatService 的 doOnNext 喂事件（与正文 / 思考累积同一处，事件串行到达）。
 * 中断时半截调用（有 Start/Args 没有 End/Result）原样保留：参数存半截、起止时间留空，
 * 回放时呈现「已取消」与实时一致。
 */
public class ToolCallRecorder {

    /** 一次调用的内部累积态：toolCallId → state；LinkedHashMap 保启动序 */
    private final Map<String, Call> calls = new LinkedHashMap<>();
    private int seq = 0;

    public synchronized void observe(AguiEvent event) {
        if (event instanceof AguiEvent.ToolCallStart start) {
            Call call = new Call(seq++, start.toolCallId(), start.toolCallName());
            call.startedAt = start.timestamp() != null ? start.timestamp() : System.currentTimeMillis();
            calls.put(start.toolCallId(), call);
        } else if (event instanceof AguiEvent.ToolCallArgs args) {
            Call call = calls.get(args.toolCallId());
            if (call != null) {
                call.argsBuilder.append(args.delta());
            }
        } else if (event instanceof AguiEvent.ToolCallEnd end) {
            Call call = calls.get(end.toolCallId());
            if (call != null && call.endedAt == null) {
                call.endedAt = end.timestamp() != null ? end.timestamp() : System.currentTimeMillis();
            }
        } else if (event instanceof AguiEvent.ToolCallResult result) {
            Call call = calls.get(result.toolCallId());
            if (call != null && call.result == null) {
                call.result = result.content();
            }
        }
    }

    /** 本轮全部工具调用（按启动序）：id 与 messageId 留空，由落库方回填；半截调用原样返回 */
    public synchronized List<ToolCall> calls() {
        List<ToolCall> snapshot = new ArrayList<>(calls.size());
        for (Call call : calls.values()) {
            ToolCall entity = new ToolCall();
            entity.setToolCallId(call.toolCallId);
            entity.setToolName(call.toolName);
            entity.setArguments(call.argsBuilder.isEmpty() ? null : call.argsBuilder.toString());
            entity.setResult(call.result);
            entity.setStartedAt(call.startedAt);
            entity.setEndedAt(call.endedAt);
            entity.setSeq(call.seq);
            snapshot.add(entity);
        }
        return snapshot;
    }

    /** toolCallId 对应的工具名（没有则 null）：状态推导时用它判别 ask_user 等待与用户停止 */
    public synchronized String toolNameOf(String toolCallId) {
        Call call = calls.get(toolCallId);
        return call == null ? null : call.toolName;
    }

    /** 单个调用的累积态；observe 与 calls() 都在 synchronized 边界内访问 */
    private static final class Call {
        final int seq;
        final String toolCallId;
        final String toolName;
        final StringBuilder argsBuilder = new StringBuilder();
        long startedAt;
        Long endedAt;
        String result;

        Call(int seq, String toolCallId, String toolName) {
            this.seq = seq;
            this.toolCallId = toolCallId;
            this.toolName = toolName;
        }
    }
}
