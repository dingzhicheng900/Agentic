package com.dzc.webagent.model;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/** 会话改名请求体 */
@Schema(description = "会话标题请求体：改名（PATCH）时 title 必填；创建会话（POST）时可整个省略，缺省标题为「新会话」")
public record RenameRequest(

        @Schema(description = "会话标题，不能为空白（空白改名返回 400）；首尾空格会被裁掉",
                example = "项目结构讨论")
        @NotBlank(message = "标题不能为空")
        String title) {
}
