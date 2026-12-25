package com.dzc.webagent.model;

import com.dzc.webagent.entity.ChatSession;
import io.swagger.v3.oas.annotations.media.Schema;

/** 会话列表项视图：updatedAt 为毫秒时间戳 */
@Schema(description = "会话列表项",
        example = """
                {"id":"9a8b7c6d-...","title":"项目结构讨论","updatedAt":1762467153482}""")
public record SessionView(

        @Schema(description = "会话 id（应用生成的 uuid，即 AgentScope 的 sessionId）",
                accessMode = Schema.AccessMode.READ_ONLY)
        String id,

        @Schema(description = "会话标题，新建为「新会话」；首次发言后自动改成内容前 30 字",
                accessMode = Schema.AccessMode.READ_ONLY)
        String title,

        @Schema(description = "最后更新时间，毫秒时间戳（发消息、改名都会 touch）；列表按此字段倒序",
                example = "1762467153482", accessMode = Schema.AccessMode.READ_ONLY)
        Long updatedAt) {

    public static SessionView of(ChatSession s) {
        return new SessionView(s.getId(), s.getTitle(), s.getUpdatedAt());
    }
}
