package com.dzc.webagent.entity;

import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.Table;
import lombok.Data;

/**
 * 消息块表实体：一轮 assistant 回复里的一个块（思考 / 正文 / 工具调用），按 seq 记录出现顺序。
 * 一轮回复在界面上是「多条助手消息 × 有序部件」（思考、一句话、工具、再思考……交替出现），不是一条；
 * content / thinking / tool_calls 平铺存不下先后与分界，回放靠这张表按与实时一致的规则还原。
 * 只服务历史回放展示，对话上下文由 AgentScope 自管。思考块与正文块存全文，工具调用块只记 toolCallId。
 */
@Data
@Table("message_blocks")
public class MessageBlock {

    @Id
    @Column(comment = "主键：应用生成的 uuid")
    private String id;

    @Column(comment = "所属 assistant 消息，指向 messages.id")
    private String messageId;

    @Column(comment = "本轮内的出现顺序（思考 / 正文 / 工具调用统一编号），仅排序用，不外露")
    private Integer seq;

    @Column(comment = "块类型：reasoning 思考 | text 正文 | tool 工具调用")
    private String kind;

    @Column(comment = "思考 / 正文全文；tool 为空")
    private String text;

    @Column(comment = "思考开始时间，毫秒（首个思考增量到达时刻）；其余为空")
    private Long startedAt;

    @Column(comment = "思考结束时间，毫秒；思考中被中断时为空")
    private Long endedAt;

    @Column(comment = "kind=tool 时指向 tool_calls.tool_call_id（参数 / 结果 / 起止在那边），其余为空")
    private String toolCallId;
}
