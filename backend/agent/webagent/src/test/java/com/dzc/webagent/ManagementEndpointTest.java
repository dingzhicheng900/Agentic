package com.dzc.webagent;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import com.dzc.webagent.support.BaseIntegrationTest;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Actuator 端点的访问级别：health 免登录 200；loggers 未登录 401、登录后可读可写
 * （POST configuredLevel 在线改级别）。项目没有角色体系，任何能注册的用户登录后都能改，当前定位单机自用。
 */
class ManagementEndpointTest extends BaseIntegrationTest {

    private static final String COOKIE = "webagent-token";
    private static final String PACKAGE = "com.dzc.webagent";

    @Autowired MockMvc mvc;

    private Level previousLevel;

    @AfterEach
    void restoreLevel() {
        if (previousLevel != null) {
            ((Logger) LoggerFactory.getLogger(PACKAGE)).setLevel(previousLevel);
            previousLevel = null;
        }
    }

    @Test
    void healthIsPublic() throws Exception {
        mvc.perform(get("/api/actuator/health"))
                .andExpect(status().isOk());
    }

    @Test
    void loggersRequireLogin() throws Exception {
        mvc.perform(get("/api/actuator/loggers"))
                .andExpect(status().isUnauthorized());
    }

    /** 登录后可读 loggers，并可在线把包级别改成 DEBUG（改完还原，避免影响其他测试的日志量） */
    @Test
    void loggersCanBeReadAndChangedAfterLogin() throws Exception {
        String cookieValue = mvc.perform(post("/api/auth/register")
                        .contentType("application/json")
                        .content("{\"username\":\"mgmt_t\",\"password\":\"secret66\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie(COOKIE).getValue();

        mvc.perform(get("/api/actuator/loggers").cookie(new Cookie(COOKIE, cookieValue)))
                .andExpect(status().isOk());
        mvc.perform(get("/api/actuator/loggers/{name}", PACKAGE).cookie(new Cookie(COOKIE, cookieValue)))
                .andExpect(status().isOk());

        Logger pkgLogger = (Logger) LoggerFactory.getLogger(PACKAGE);
        previousLevel = pkgLogger.getLevel();
        // Actuator 的写操作返回 204 No Content
        mvc.perform(post("/api/actuator/loggers/{name}", PACKAGE)
                        .cookie(new Cookie(COOKIE, cookieValue))
                        .contentType("application/json")
                        .content("{\"configuredLevel\":\"DEBUG\"}"))
                .andExpect(status().isNoContent());
        assertThat(pkgLogger.getLevel()).isEqualTo(Level.DEBUG);
    }
}
