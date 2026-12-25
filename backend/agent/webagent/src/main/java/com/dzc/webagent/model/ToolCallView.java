package com.dzc.webagent.model;

import com.dzc.webagent.entity.ToolCall;
import io.swagger.v3.oas.annotations.media.Schema;

/** 单次工具调用视图：只服务历史回放展示；seq 是排序用的内部字段，不外露 */
@Schema(description = "历史里一次工具调用的过程记录（参数、结果、起止时间）",
        example = """
                {"toolCallId":"call_1","toolName":"read_file","arguments":"{\\"path\\":\\"a.md\\"}","result":"文件内容","startedAt":1762467153482,"endedAt":1762467154482}""")
public record ToolCallView(

        @Schema(description = "AG-UI 协议 toolCallId（a2ui 画面按它关联 surfaceId）",
                accessMode = Schema.AccessMode.READ_ONLY)
        String toolCallId,

        @Schema(description = "原始工具名（内置 / MCP / skill / a2ui 一视同仁，前端按它查中文标签）",
                accessMode = Schema.AccessMode.READ_ONLY)
        String toolName,

        @Schema(description = "参数 JSON 原文；被中断未收齐时为半截，没有参数时为 null",
                nullable = true, accessMode = Schema.AccessMode.READ_ONLY)
        String arguments,

        @Schema(description = "结果文本；被中断无结果时为 null（回放按无结果呈现「已取消」或「等待确认」）",
                nullable = true, accessMode = Schema.AccessMode.READ_ONLY)
        String result,

        @Schema(description = "工具调用开始时刻，毫秒时间戳（供耗时显示）",
                nullable = true, example = "1762467153482", accessMode = Schema.AccessMode.READ_ONLY)
        Long startedAt,

        @Schema(description = "工具调用结束时刻，毫秒时间戳；未结束即被中断时为 null",
                nullable = true, example = "1762467154482", accessMode = Schema.AccessMode.READ_ONLY)
        Long endedAt) {

    public static ToolCallView of(ToolCall call) {
        return new ToolCallView(call.getToolCallId(), call.getToolName(), call.getArguments(),
                call.getResult(), call.getStartedAt(), call.getEndedAt());
    }
}
