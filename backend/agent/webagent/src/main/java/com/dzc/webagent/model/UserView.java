package com.dzc.webagent.model;

import com.dzc.webagent.entity.User;
import io.swagger.v3.oas.annotations.media.Schema;

/** 用户信息视图：只暴露 id（uuid）与用户名，永不带 passwordHash */
@Schema(description = "当前登录用户信息（不含密码哈希）",
        example = """
                {"id":"1f2e3d4c-...","username":"zhangsan"}""")
public record UserView(

        @Schema(description = "用户 id（uuid），同时充当 AgentScope 的 userId",
                accessMode = Schema.AccessMode.READ_ONLY)
        String id,

        @Schema(description = "用户名", accessMode = Schema.AccessMode.READ_ONLY)
        String username) {

    public static UserView of(User user) {
        return new UserView(user.getId(), user.getUsername());
    }
}
