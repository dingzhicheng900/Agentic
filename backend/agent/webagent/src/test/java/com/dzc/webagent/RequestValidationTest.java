package com.dzc.webagent;

import com.dzc.webagent.support.BaseIntegrationTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 请求体校验的 MockMvc 黑盒测试：非法入参统一 400，失败信封的 message 为约束上声明的中文文案、code 为错误码。
 * 注册/登录走 Bean Validation；AG-UI 的 RunAgentInput 是第三方模型，挂不了约束注解，由端点解析与业务规则拒绝。
 */
class RequestValidationTest extends BaseIntegrationTest {

    private static final String COOKIE = "webagent-token";

    @Autowired MockMvc mvc;
    // Boot 4 上下文没有 Jackson 2 的 ObjectMapper bean，这里仅本地解析建会话的响应体
    private final ObjectMapper om = new ObjectMapper();

    @Test
    void invalidRegisterInputIs400() throws Exception {
        // 用户名过短：只违反 @Size
        assertRegisterRejected("{\"username\":\"a\",\"password\":\"secret66\"}",
                "用户名长度需在 2-32 个字符之间");
        // 缺少密码：只违反 @NotBlank
        assertRegisterRejected("{\"username\":\"val_a\"}", "密码不能为空");
        // 用户名是两个空格：长度够，但违反 @NotBlank
        assertRegisterRejected("{\"username\":\"  \",\"password\":\"secret66\"}", "用户名不能为空");
    }

    @Test
    void invalidLoginInputIs400() throws Exception {
        // 格式不对直接 400，不会走到「用户名或密码错误」
        assertLoginRejected("{\"username\":\"a\",\"password\":\"secret66\"}",
                "用户名长度需在 2-32 个字符之间");
        assertLoginRejected("{\"username\":\"val_b\"}", "密码不能为空");
    }

    @Test
    void invalidRunInputIs400() throws Exception {
        String cookieValue = registerAndCookie("val_c");
        String sessionId = om.readTree(mvc.perform(post("/api/sessions")
                        .cookie(new Cookie(COOKIE, cookieValue))
                        .contentType("application/json")
                        .content("{}"))
                .andReturn().getResponse().getContentAsString()).get("data").get("id").asText();

        // JSON 语法错误、缺 threadId/runId：不是合法的 RunAgentInput（content 类型不对同理）
        assertRunRejected(cookieValue, "not json", "请求体不是合法的 AG-UI RunAgentInput");
        assertRunRejected(cookieValue, "{}", "请求体不是合法的 AG-UI RunAgentInput");
        assertRunRejected(cookieValue, runInput(sessionId, "{\"bad\":1}"),
                "请求体不是合法的 AG-UI RunAgentInput");
        // 结构合法，但既没有消息也没有 resume
        assertRunRejected(cookieValue, runInput(sessionId, "\"  \""), "消息内容不能为空");

        // 未登录一律 401
        mvc.perform(post("/api/agui")
                        .contentType("application/json")
                        .content(runInput(sessionId, "\"你好\"")))
                .andExpect(status().isUnauthorized());
    }

    /** AG-UI RunAgentInput 请求体：threadId 填会话 id，带一条 user 消息；content 是未加工的 JSON 值（字符串要自带引号） */
    private static String runInput(String sessionId, String contentJson) {
        return "{\"threadId\":\"%s\",\"runId\":\"r1\",\"messages\":[{\"id\":\"m1\",\"role\":\"user\",\"content\":%s}]}"
                .formatted(sessionId, contentJson);
    }

    private void assertRunRejected(String cookieValue, String body, String error) throws Exception {
        mvc.perform(post("/api/agui")
                        .cookie(new Cookie(COOKIE, cookieValue))
                        .contentType("application/json")
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(error));
    }

    private void assertRegisterRejected(String body, String error) throws Exception {
        mvc.perform(post("/api/auth/register")
                        .contentType("application/json")
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"))
                .andExpect(jsonPath("$.message").value(error));
    }

    private void assertLoginRejected(String body, String error) throws Exception {
        mvc.perform(post("/api/auth/login")
                        .contentType("application/json")
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"))
                .andExpect(jsonPath("$.message").value(error));
    }

    private String registerAndCookie(String username) throws Exception {
        return mvc.perform(post("/api/auth/register")
                        .contentType("application/json")
                        .content("{\"username\":\"%s\",\"password\":\"secret66\"}".formatted(username)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie(COOKIE).getValue();
    }
}
