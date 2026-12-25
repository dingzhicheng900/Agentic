package com.dzc.webagent;

import com.dzc.webagent.support.BaseIntegrationTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.agentscope.core.event.AgentEndEvent;
import io.agentscope.core.event.AgentStartEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import reactor.core.publisher.Flux;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** AG-UI 端点的 MockMvc 黑盒测试：登录态 → RunAgentInput 解析 → AG-UI 事件流 → SSE 帧。 */
class AguiChatEndpointTest extends BaseIntegrationTest {

    private static final String COOKIE = "webagent-token";

    @Autowired MockMvc mvc;
    // Boot 4 上下文没有 Jackson 2 的 ObjectMapper bean，这里仅本地解析建会话的响应体
    private final ObjectMapper om = new ObjectMapper();

    @Test
    void returnsSseStreamOfAguiEvents() throws Exception {
        String cookieValue = registerAndGetCookie("agui_t");
        String sessionId = om.readTree(mvc.perform(post("/api/sessions")
                        .cookie(new Cookie(COOKIE, cookieValue))
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("data").get("id").asText();

        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.just(
                new AgentStartEvent(sessionId, "r1", "web-agent"),
                new TextBlockDeltaEvent("r1", "b1", "你好"),
                new AgentEndEvent("r1")));

        // MockMvc 的 perform 不等 async 完成：SSE 帧在 executor 线程上逐帧写，流收尾（RUN_FINISHED 之后）才 complete。
        // 先等 async 结果，再做 asyncDispatch 走完 MVC 生命周期
        MvcResult started = mvc.perform(post("/api/agui")
                        .cookie(new Cookie(COOKIE, cookieValue))
                        .contentType("application/json")
                        .content("""
                                {"threadId":"%s","runId":"run-1",
                                 "messages":[{"id":"m1","role":"user","content":"打招呼"}]}""".formatted(sessionId)))
                .andExpect(request().asyncStarted())
                .andReturn();
        started.getAsyncResult(5000);

        MvcResult result = mvc.perform(asyncDispatch(started))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/event-stream"))
                .andReturn();

        // 每帧一个 AG-UI 事件：RUN_STARTED 开、RUN_FINISHED 收尾，带会话 id 与本轮 runId
        String sse = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(sse)
                .contains("data: {\"type\":\"RUN_STARTED\",\"threadId\":\"" + sessionId + "\",\"runId\":\"run-1\"")
                .contains("\"type\":\"TEXT_MESSAGE_CONTENT\",\"threadId\":\"" + sessionId + "\"")
                .contains("\"delta\":\"你好\"")
                .contains("data: {\"type\":\"RUN_FINISHED\",\"threadId\":\"" + sessionId + "\",\"runId\":\"run-1\"}")
                .doesNotContain("\"type\":\"RUN_ERROR\"");
    }

    @Test
    void acceptsRunInputSentByOfficialTsClient() throws Exception {
        String cookieValue = registerAndGetCookie("agui_tsclient");
        String sessionId = om.readTree(mvc.perform(post("/api/sessions")
                        .cookie(new Cookie(COOKIE, cookieValue))
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("data").get("id").asText();
        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.just(
                new AgentStartEvent(sessionId, "run-9", "web-agent"),
                new AgentEndEvent("run-9")));

        // @ag-ui/client 1.0.5 的 HttpAgent 每轮实际发出的形态：带全量字段与 protocolVersion，不能被判成非法请求体
        MvcResult started = mvc.perform(post("/api/agui")
                        .cookie(new Cookie(COOKIE, cookieValue))
                        .contentType("application/json")
                        .content("""
                                {"threadId":"%s","runId":"run-9",
                                 "messages":[{"id":"m1","role":"user","content":"打招呼"}],
                                 "tools":[],"context":[],"state":{},"forwardedProps":{},
                                 "protocolVersion":"1.0"}""".formatted(sessionId)))
                .andExpect(request().asyncStarted())
                .andReturn();
        started.getAsyncResult(5000);

        String sse = mvc.perform(asyncDispatch(started))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(sse).contains("\"type\":\"RUN_FINISHED\"").doesNotContain("\"type\":\"RUN_ERROR\"");
    }

    @Test
    void streamErrorsAreJsonWhenClientOnlyAcceptsEventStream() throws Exception {
        String cookieValue = registerAndGetCookie("agui_accept");
        String sessionId = om.readTree(mvc.perform(post("/api/sessions")
                        .cookie(new Cookie(COOKIE, cookieValue))
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("data").get("id").asText();

        // AG-UI 客户端请求 /api/agui 时只声明 Accept: text/event-stream：
        // 错误体若走内容协商就写不出 JSON，异常处理器自身失败，4xx 会变成 500
        mvc.perform(post("/api/agui")
                        .cookie(new Cookie(COOKIE, cookieValue))
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"threadId\":\"%s\",\"runId\":\"run-1\",\"messages\":[]}".formatted(sessionId)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.message").value("消息内容不能为空"));

        // 未登录同理：必须是 401，前端据此跳登录页
        mvc.perform(post("/api/agui")
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"threadId":"%s","runId":"run-1",
                                 "messages":[{"id":"m1","role":"user","content":"你好"}]}""".formatted(sessionId)))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.message").value("未登录或登录已过期"));
    }

    private String registerAndGetCookie(String username) throws Exception {
        return mvc.perform(post("/api/auth/register")
                        .contentType("application/json")
                        .content("{\"username\":\"%s\",\"password\":\"secret66\"}".formatted(username)))
                .andExpect(status().isOk())
                .andExpect(cookie().exists(COOKIE))
                .andReturn().getResponse().getCookie(COOKIE).getValue();
    }
}
