package com.dzc.webagent.entity;

import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.Table;
import lombok.Data;

/**
 * 会话表实体。id 是应用生成的 uuid，与 AgentScope 的 sessionId 同值：
 * web 层管列表/归属/展示历史，AgentScope 按 (userId, sessionId) 管对话上下文。
 */
@Data
@Table("sessions")
public class ChatSession {

    @Id
    @Column(comment = "主键：应用生成的 uuid，与 AgentScope 的 sessionId 同值")
    private String id;

    @Column(comment = "归属用户，指向 users.id（归属校验用它）")
    private String userId;

    @Column(comment = "会话标题，默认「新会话」，首条发言后取内容截断")
    private String title;

    @Column(comment = "创建时间，毫秒时间戳")
    private Long createdAt;

    @Column(comment = "最近活跃时间，毫秒时间戳，会话列表按它倒序")
    private Long updatedAt;
}
