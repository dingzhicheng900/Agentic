package com.dzc.webagent.model;

import com.dzc.webagent.entity.MessageBlock;
import io.swagger.v3.oas.annotations.media.Schema;

/** 一轮回复里的一个块：只服务历史回放展示，按出现顺序排列；seq 是排序用的内部字段，不外露 */
@Schema(description = "历史里一轮回复的一个块（思考 / 正文 / 工具调用，按出现顺序）",
        example = """
                {"kind":"text","text":"我先看看仓库里有什么。","startedAt":null,"endedAt":null,"toolCallId":null}""")
public record MessageBlockView(

        @Schema(description = "块类型：reasoning 思考 | text 正文 | tool 工具调用",
                allowableValues = {"reasoning", "text", "tool"}, accessMode = Schema.AccessMode.READ_ONLY)
        String kind,

        @Schema(description = "思考 / 正文全文；工具调用块为 null。全是空白的正文块不渲染，但回放按它还原消息分界",
                nullable = true, accessMode = Schema.AccessMode.READ_ONLY)
        String text,

        @Schema(description = "思考开始时间，毫秒时间戳；非思考块为 null",
                nullable = true, example = "1762467153482", accessMode = Schema.AccessMode.READ_ONLY)
        Long startedAt,

        @Schema(description = "思考结束时间，毫秒时间戳；思考中被中断或非思考块为 null",
                nullable = true, example = "1762467154482", accessMode = Schema.AccessMode.READ_ONLY)
        Long endedAt,

        @Schema(description = "工具调用块对应的 AG-UI toolCallId（参数 / 结果 / 起止在 toolCalls 里）；其余为 null",
                nullable = true, accessMode = Schema.AccessMode.READ_ONLY)
        String toolCallId) {

    public static MessageBlockView of(MessageBlock block) {
        return new MessageBlockView(block.getKind(), block.getText(), block.getStartedAt(),
                block.getEndedAt(), block.getToolCallId());
    }
}
