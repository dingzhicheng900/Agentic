package com.dzc.webagent.auth;

import cn.dev33.satoken.stp.StpUtil;
import lombok.experimental.UtilityClass;

/** 从 Sa-Token 会话取当前登录用户 id（users.id，uuid 字符串；即 AgentScope 的 userId）。 */
@UtilityClass
public class CurrentUser {

    public static String id() {
        return StpUtil.getLoginIdAsString();
    }
}
