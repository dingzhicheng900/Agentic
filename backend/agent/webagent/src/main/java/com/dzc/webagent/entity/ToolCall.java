package com.dzc.webagent.entity;

import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.Table;
import lombok.Data;

/**
 * 工具调用表实体：本轮 assistant 消息内一次工具调用的完整过程（参数、结果、起止时间），
 * MCP / skill / 内置 / a2ui 一视同仁。只服务历史回放展示，对话上下文由 AgentScope 自管。
 * 一条消息多个工具调用，按 seq（启动顺序）排序；toolCallId 是 AG-UI 协议 id，a2ui 画面按它关联 surfaceId。
 */
@Data
@Table("tool_calls")
public class ToolCall {

    @Id
    @Column(comment = "主键：应用生成的 uuid")
    private String id;

    @Column(comment = "所属 assistant 消息，指向 messages.id")
    private String messageId;

    @Column(comment = "AG-UI 协议 toolCallId（a2ui 画面按它关联 surfaceId）")
    private String toolCallId;

    @Column(comment = "原始工具名（内置 / MCP / skill / a2ui 一视同仁）")
    private String toolName;

    @Column(comment = "参数 JSON 原文（TOOL_CALL_ARGS 增量拼接），未收齐即被中断时为半截")
    private String arguments;

    @Column(comment = "结果文本（TOOL_CALL_RESULT.content；被中断无结果时为空）")
    private String result;

    @Column(comment = "TOOL_CALL_START 时刻，毫秒（供耗时显示）")
    private Long startedAt;

    @Column(comment = "TOOL_CALL_END 时刻，毫秒；未 End 即被中断时为空")
    private Long endedAt;

    @Column(comment = "同一消息内的启动顺序（毫秒时间戳会撞，按启动序），仅排序用，不外露")
    private Integer seq;
}
