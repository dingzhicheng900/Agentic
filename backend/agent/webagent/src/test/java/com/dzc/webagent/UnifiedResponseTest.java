package com.dzc.webagent;

import com.dzc.webagent.support.BaseIntegrationTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 统一响应信封的黑盒测试：成功体被 ApiResultAdvice 包装、void 接口产出空信封、
 * 失败体带错误码与 traceId；客户端错误（畸形 JSON / 405 / 415）不再落成 500；Actuator 不包装。
 */
class UnifiedResponseTest extends BaseIntegrationTest {

    private static final String COOKIE = "webagent-token";

    @Autowired MockMvc mvc;
    private final ObjectMapper om = new ObjectMapper();

    /** 建会话并返回 id */
    private String createSession(String cookieValue) throws Exception {
        return om.readTree(mvc.perform(post("/api/sessions")
                        .cookie(new Cookie(COOKIE, cookieValue))
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("data").get("id").asText();
    }

    private String registerAndGetCookie(String username) throws Exception {
        return mvc.perform(post("/api/auth/register")
                        .contentType("application/json")
                        .content("{\"username\":\"%s\",\"password\":\"secret66\"}".formatted(username)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.id").isNotEmpty())
                .andExpect(jsonPath("$.data.username").value(username))
                .andReturn().getResponse().getCookie(COOKIE).getValue();
    }

    @Test
    void listResponsesAreWrappedAsEnvelope() throws Exception {
        String cookieValue = registerAndGetCookie("unified_list");

        mvc.perform(get("/api/sessions").cookie(new Cookie(COOKIE, cookieValue)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.traceId").doesNotExist())
                .andExpect(jsonPath("$.data").isArray());
    }

    /** 改名 / 中断 / 删除 / 登出四个 void 接口：{"code":"OK","message":"ok","data":null}，无 traceId */
    @Test
    void voidEndpointsReturnEmptyEnvelope() throws Exception {
        String cookieValue = registerAndGetCookie("unified_void");
        String sessionId = createSession(cookieValue);

        mvc.perform(patch("/api/sessions/{id}", sessionId)
                        .cookie(new Cookie(COOKIE, cookieValue))
                        .contentType("application/json")
                        .content("{\"title\":\"新名字\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));

        mvc.perform(post("/api/sessions/{id}/stop", sessionId).cookie(new Cookie(COOKIE, cookieValue)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));

        mvc.perform(delete("/api/sessions/{id}", sessionId).cookie(new Cookie(COOKIE, cookieValue)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));

        // 登出放最后：登出会让 token 失效，Cookie 带不动后续请求
        mvc.perform(post("/api/auth/logout").cookie(new Cookie(COOKIE, cookieValue)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.traceId").doesNotExist());
    }

    /** 未登录 401：code=UNAUTHORIZED、data=null、失败体 traceId 与响应头 X-Trace-Id 一致 */
    @Test
    void unauthorizedFailureCarriesTraceIdMatchingHeader() throws Exception {
        MvcResult result = mvc.perform(get("/api/sessions"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(header().exists("X-Trace-Id"))
                .andReturn();
        JsonNode body = om.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("traceId").asText()).isEqualTo(result.getResponse().getHeader("X-Trace-Id"));
    }

    /** 登录体 JSON 畸形：400 INVALID_PARAMETER（之前落兜底 handler 变 500） */
    @Test
    void malformedJsonBodyIs400Not500() throws Exception {
        mvc.perform(post("/api/auth/login")
                        .contentType("application/json")
                        .content("{\"username\": \"broken"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"))
                .andExpect(jsonPath("$.message").value("请求体不是合法的 JSON"));
    }

    /** PUT 到只有 POST 的路径：405 METHOD_NOT_ALLOWED */
    @Test
    void wrongMethodIs405() throws Exception {
        mvc.perform(put("/api/auth/login")
                        .contentType("application/json")
                        .content("{\"username\":\"unified_m\",\"password\":\"secret66\"}"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    /** Content-Type 不支持：415 UNSUPPORTED_MEDIA_TYPE */
    @Test
    void unsupportedContentTypeIs415() throws Exception {
        mvc.perform(post("/api/auth/login")
                        .contentType("text/plain")
                        .content("{\"username\":\"unified_c\",\"password\":\"secret66\"}"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    /** Actuator 健康检查不包装：还是裸的 {"status":"UP"} */
    @Test
    void actuatorHealthIsNotWrapped() throws Exception {
        mvc.perform(get("/api/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.code").doesNotExist());
    }
}
