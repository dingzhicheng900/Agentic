package com.dzc.webagent.entity;

import com.dzc.webagent.entity.enums.MessageRole;
import com.dzc.webagent.entity.enums.MessageStatus;
import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.Table;
import lombok.Data;

/**
 * 消息表实体：展示用历史；Agent 上下文由 AgentScope 自身持久化，两者同流程各自写入。
 * id 是 uuid（无时序），历史消息排序一律按 createdAt。
 */
@Data
@Table("messages")
public class Message {

    @Id
    @Column(comment = "主键：应用生成的 uuid，无时序，排序按 createdAt")
    private String id;

    @Column(comment = "所属会话，指向 sessions.id")
    private String sessionId;

    @Column(comment = "消息角色：user | assistant")
    private MessageRole role;

    @Column(comment = "消息正文")
    private String content;

    /** 用户操作消息的 kind 值：界面卡片动作的展示层记录 */
    public static final String KIND_USER_ACTION = "user_action";

    @Column(comment = "消息类型标记：user_action 用户操作消息（界面卡片动作）；NULL 普通消息（老数据）")
    private String kind;

    @Column(comment = "思考过程全文（模型返回 reasoning 时才有），可为空")
    private String thinking;

    @Column(comment = "A2UI 数据：assistant 行为本轮画面记录 JSON 数组（[{toolCallId,toolName,surfaceId,operations}]），"
            + "user_action 行为动作对象 JSON，其余为空")
    private String a2ui;

    @Column(comment = "本轮结束状态：completed 完成 | stopped 被中断 | error 出错；NULL 视为 completed（老数据）")
    private MessageStatus status;

    @Column(comment = "思考开始时间，毫秒（首个思考增量到达时刻），供回放显示思考耗时")
    private Long thinkingStartedAt;

    @Column(comment = "思考结束时间，毫秒；思考中被中断时为空")
    private Long thinkingEndedAt;

    @Column(comment = "落库时间，毫秒时间戳，历史消息按它升序")
    private Long createdAt;
}
