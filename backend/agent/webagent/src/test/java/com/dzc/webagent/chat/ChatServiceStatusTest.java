package com.dzc.webagent.chat;

import com.dzc.webagent.entity.enums.MessageStatus;
import io.agentscope.core.agui.event.AguiEvent;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.SignalType;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 状态推导的纯单测：RUN_ERROR / interrupt 中断 / 断连 / 正常结束四类信号 → completed|stopped|error。
 * 事件签名按 AguiEvent 2.0.5 真实字段构造（ToolCallStart 的 toolCallName 字段名容易记错，见设计文档 2.1）。
 */
class ChatServiceStatusTest {

    private static ToolCallRecorder recorderWith(String toolCallId, String toolName) {
        ToolCallRecorder recorder = new ToolCallRecorder();
        recorder.observe(new AguiEvent.ToolCallStart("t", "r", toolCallId, toolName));
        return recorder;
    }

    private static AguiEvent.Interrupt interruptOf(String toolCallId) {
        return new AguiEvent.Interrupt("i1", "reason", "等待用户", toolCallId, null, null, null);
    }

    @Test
    void runErrorWinsOverEverything() {
        ToolCallRecorder recorder = recorderWith("c1", "ask_user");
        assertThat(ChatService.deriveStatus(true, List.of(interruptOf("c1")), recorder, SignalType.CANCEL))
                .isEqualTo(MessageStatus.ERROR);
    }

    @Test
    void askUserInterruptIsWaitingNotStopped() {
        // ask_user 等待回答：有 interrupt outcome 但不算被停止
        ToolCallRecorder recorder = recorderWith("c1", "ask_user");
        assertThat(ChatService.deriveStatus(false, List.of(interruptOf("c1")), recorder, SignalType.ON_COMPLETE))
                .isEqualTo(MessageStatus.COMPLETED);
    }

    @Test
    void interruptOnOtherToolMeansStopped() {
        ToolCallRecorder recorder = recorderWith("c1", "bash");
        assertThat(ChatService.deriveStatus(false, List.of(interruptOf("c1")), recorder, SignalType.ON_COMPLETE))
                .isEqualTo(MessageStatus.STOPPED);
    }

    @Test
    void interruptWithoutToolCallIdMeansStopped() {
        // toolCallId 为空对照不到任何工具：按用户停止处理
        assertThat(ChatService.deriveStatus(false, List.of(interruptOf(null)), recorderWith("c1", "ask_user"),
                SignalType.ON_COMPLETE)).isEqualTo(MessageStatus.STOPPED);
        assertThat(ChatService.deriveStatus(false, List.of(interruptOf("c1")), new ToolCallRecorder(),
                SignalType.ON_COMPLETE)).isEqualTo(MessageStatus.STOPPED);
    }

    @Test
    void cancelSignalMeansStopped() {
        assertThat(ChatService.deriveStatus(false, null, new ToolCallRecorder(), SignalType.CANCEL))
                .isEqualTo(MessageStatus.STOPPED);
    }

    @Test
    void normalFinishMeansCompleted() {
        assertThat(ChatService.deriveStatus(false, null, new ToolCallRecorder(), SignalType.ON_COMPLETE))
                .isEqualTo(MessageStatus.COMPLETED);
    }
}
