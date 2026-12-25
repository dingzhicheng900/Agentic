package com.dzc.webagent.model;

import com.dzc.webagent.entity.Message;
import com.dzc.webagent.entity.MessageBlock;
import com.dzc.webagent.entity.ToolCall;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 消息视图：id 为 uuid，createdAt 为毫秒时间戳；thinking / a2ui / status / toolCalls / blocks 可为 null，前端据此
 * 渲染折叠块、恢复画面或呈现过程记录。
 */
@Schema(description = "一条历史消息（展示历史，非模型上下文）",
        example = """
                {"id":"6f1c2a3b-...","role":"assistant","content":"这是回复正文","thinking":"这是思考过程","a2ui":null,"status":"completed","toolCalls":[],"blocks":[],"createdAt":1762467153482}""")
public record MessageView(

        @Schema(description = "消息 id（应用生成的 uuid）", accessMode = Schema.AccessMode.READ_ONLY)
        String id,

        @Schema(description = "消息角色", allowableValues = {"user", "assistant"},
                accessMode = Schema.AccessMode.READ_ONLY)
        String role,

        @Schema(description = "消息类型标记：user_action 用户操作消息（界面卡片动作，前端渲染为系统操作条）；"
                + "null 为普通消息（老数据）",
                nullable = true, allowableValues = {"user_action"},
                accessMode = Schema.AccessMode.READ_ONLY)
        String kind,

        @Schema(description = "消息正文（Markdown 原文）", accessMode = Schema.AccessMode.READ_ONLY)
        String content,

        @Schema(description = "模型思考过程；模型未开启思考或该轮无思考时为 null",
                nullable = true, accessMode = Schema.AccessMode.READ_ONLY)
        String thinking,

        @Schema(description = "本轮携带的 A2UI 画面记录，JSON 数组字符串"
                + "（[{toolCallId,toolName,surfaceId,operations}]），该轮无画面时为 null",
                nullable = true, accessMode = Schema.AccessMode.READ_ONLY)
        String a2ui,

        @Schema(description = "本轮结束状态：completed 完成 | stopped 被中断 | error 出错；"
                + "null 为老数据（视为 completed）",
                nullable = true, allowableValues = {"completed", "stopped", "error"},
                accessMode = Schema.AccessMode.READ_ONLY)
        String status,

        @Schema(description = "该轮全部工具调用过程（按启动序），无工具调用时为 null。"
                + "老会话可能没有该记录，带画面的轮次按 a2ui 占位回退",
                nullable = true, accessMode = Schema.AccessMode.READ_ONLY)
        List<ToolCallView> toolCalls,

        @Schema(description = "该轮回复的有序块序列（思考 / 正文 / 工具调用按出现顺序），回放按它还原成与实时一致的多条助手消息。"
                + "该表上线之前的老数据为 null，回放退回拍平形态",
                nullable = true, accessMode = Schema.AccessMode.READ_ONLY)
        List<MessageBlockView> blocks,

        @Schema(description = "思考开始时间，毫秒时间戳（供回放显示思考耗时）；无思考时为 null",
                nullable = true, example = "1762467153482", accessMode = Schema.AccessMode.READ_ONLY)
        Long thinkingStartedAt,

        @Schema(description = "思考结束时间，毫秒时间戳；思考中被中断时为 null",
                nullable = true, example = "1762467154482", accessMode = Schema.AccessMode.READ_ONLY)
        Long thinkingEndedAt,

        @Schema(description = "落库时间，毫秒时间戳；历史按此字段升序排列（uuid 无时序，不能用 id 排序）",
                example = "1762467153482", accessMode = Schema.AccessMode.READ_ONLY)
        Long createdAt) {

    /** 无工具调用、无块的轻量映射（user 消息等）；assistant 消息走 of(Message, List<ToolCall>, List<MessageBlock>) */
    public static MessageView of(Message m) {
        return of(m, List.of(), List.of());
    }

    public static MessageView of(Message m, List<ToolCall> toolCalls, List<MessageBlock> blocks) {
        List<ToolCallView> callViews = toolCalls == null || toolCalls.isEmpty() ? null
                : toolCalls.stream().map(ToolCallView::of).toList();
        List<MessageBlockView> blockViews = blocks == null || blocks.isEmpty() ? null
                : blocks.stream().map(MessageBlockView::of).toList();
        return new MessageView(m.getId(), m.getRole().getValue(), m.getKind(), m.getContent(), m.getThinking(),
                m.getA2ui(), m.getStatus() == null ? null : m.getStatus().getValue(), callViews, blockViews,
                m.getThinkingStartedAt(), m.getThinkingEndedAt(), m.getCreatedAt());
    }
}
