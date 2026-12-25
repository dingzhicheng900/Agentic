package com.dzc.webagent;

import com.dzc.webagent.support.BaseIntegrationTest;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 跨域（CorsConfig）与未知路径 404 的 MockMvc 黑盒测试：预检、非白名单来源、错误响应上的 CORS 头。 */
class CorsTest extends BaseIntegrationTest {

    private static final String COOKIE = "webagent-token";
    private static final String FRONTEND = "http://localhost:5173";

    @Autowired MockMvc mvc;

    @Test
    void preflightFromAllowedOriginIsAnsweredWithoutLogin() throws Exception {
        // 预检不带 Cookie：必须绕过登录校验，否则前端所有跨域请求都挂在预检上
        mvc.perform(options("/api/agui")
                        .header("Origin", FRONTEND)
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type,accept"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", FRONTEND))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"))
                .andExpect(header().string("Access-Control-Allow-Methods", containsString("POST")));

        // 127.0.0.1 与 localhost 是两个来源，默认都在白名单里
        mvc.perform(options("/api/sessions")
                        .header("Origin", "http://127.0.0.1:5173")
                        .header("Access-Control-Request-Method", "DELETE"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://127.0.0.1:5173"))
                .andExpect(header().string("Access-Control-Allow-Methods", containsString("DELETE")));
    }

    @Test
    void preflightFromOtherOriginIsRejected() throws Exception {
        mvc.perform(options("/api/sessions")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void responsesCarryCorsHeaders() throws Exception {
        mvc.perform(get("/api/actuator/health").header("Origin", FRONTEND))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", FRONTEND))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));

        // 未登录的 401 也要带 CORS 头，浏览器才把响应交给前端，前端才能提示去登录
        mvc.perform(get("/api/sessions").header("Origin", FRONTEND))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Access-Control-Allow-Origin", FRONTEND))
                .andExpect(jsonPath("$.message").value("未登录或登录已过期"));
    }

    @Test
    void unknownApiPathIs404InsteadOf500() throws Exception {
        String cookieValue = mvc.perform(post("/api/auth/register")
                        .contentType("application/json")
                        .content("{\"username\":\"cors_t\",\"password\":\"secret66\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie(COOKIE).getValue();

        // 登录后访问不存在的接口：404，不再落到兜底 handler 变成 500
        mvc.perform(get("/api/no-such-endpoint").cookie(new Cookie(COOKIE, cookieValue)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ENDPOINT_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("接口不存在"));

        // 后端只提供 API，非 /api 的路径同样 404
        mvc.perform(get("/no-such-path"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("接口不存在"));
    }
}
