package com.dzc.webagent;

import com.dzc.webagent.support.BaseIntegrationTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 注册/登录/me/登出 与鉴权拦截、会话归属的 MockMvc 黑盒测试（走真实 Sa-Token + PostgreSQL）。 */
class AuthFlowTest extends BaseIntegrationTest {

    private static final String COOKIE = "webagent-token";

    @Autowired MockMvc mvc;
    // Boot 4 上下文没有 Jackson 2 的 ObjectMapper bean（web 序列化走 Jackson 3），这里仅本地解析响应体
    private final ObjectMapper om = new ObjectMapper();

    private String registerAndGetCookie(String username) throws Exception {
        return mvc.perform(post("/api/auth/register")
                        .contentType("application/json")
                        .content("{\"username\":\"%s\",\"password\":\"secret66\"}".formatted(username)))
                .andExpect(status().isOk())
                .andExpect(cookie().exists(COOKIE))
                .andReturn().getResponse().getCookie(COOKIE).getValue();
    }

    private String createSession(String cookieValue) throws Exception {
        return mvc.perform(post("/api/sessions")
                        .cookie(new Cookie(COOKIE, cookieValue))
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void registerLoginMe() throws Exception {
        String cookieValue = registerAndGetCookie("alice_t");

        mvc.perform(get("/api/auth/me").cookie(new Cookie(COOKIE, cookieValue)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("alice_t"));

        // 登录已有账号
        mvc.perform(post("/api/auth/login")
                        .contentType("application/json")
                        .content("{\"username\":\"alice_t\",\"password\":\"secret66\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("alice_t"));

        // 登出后 me 应 401
        mvc.perform(post("/api/auth/logout").cookie(new Cookie(COOKIE, cookieValue)))
                .andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").cookie(new Cookie(COOKIE, cookieValue)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void wrongPasswordIs401() throws Exception {
        registerAndGetCookie("bob_t");
        mvc.perform(post("/api/auth/login")
                        .contentType("application/json")
                        .content("{\"username\":\"bob_t\",\"password\":\"wrong123\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unauthorizedRequestsAreRejected() throws Exception {
        mvc.perform(get("/api/sessions")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void duplicateUsernameIs400() throws Exception {
        registerAndGetCookie("carol_t");
        mvc.perform(post("/api/auth/register")
                        .contentType("application/json")
                        .content("{\"username\":\"carol_t\",\"password\":\"secret66\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sessionsAreIsolatedBetweenUsers() throws Exception {
        String alice = registerAndGetCookie("alice2_t");
        String bob = registerAndGetCookie("bob2_t");

        JsonNode session = om.readTree(createSession(alice));
        String sessionId = session.get("data").get("id").asText();

        // bob 看 alice 的会话：详情 404、列表为空
        mvc.perform(get("/api/sessions/{id}/messages", sessionId).cookie(new Cookie(COOKIE, bob)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/sessions").cookie(new Cookie(COOKIE, bob)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));

        // alice 自己可见，且能改名
        mvc.perform(get("/api/sessions/{id}/messages", sessionId).cookie(new Cookie(COOKIE, alice)))
                .andExpect(status().isOk());
        mvc.perform(patch("/api/sessions/{id}", sessionId)
                        .cookie(new Cookie(COOKIE, alice))
                        .contentType("application/json")
                        .content("{\"title\":\"我的会话\"}"))
                .andExpect(status().isOk());
    }
}
