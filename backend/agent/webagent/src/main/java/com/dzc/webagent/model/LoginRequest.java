package com.dzc.webagent.model;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 登录请求体 */
@Schema(description = "登录请求体")
public record LoginRequest(

        @Schema(description = "用户名", example = "zhangsan")
        @NotBlank(message = "用户名不能为空")
        @Size(min = 2, max = 32, message = "用户名长度需在 2-32 个字符之间")
        String username,

        @Schema(description = "明文密码（服务端只做 BCrypt 校验，不落库）", example = "123456")
        @NotBlank(message = "密码不能为空")
        @Size(min = 6, max = 64, message = "密码长度需在 6-64 个字符之间")
        String password) {
}
