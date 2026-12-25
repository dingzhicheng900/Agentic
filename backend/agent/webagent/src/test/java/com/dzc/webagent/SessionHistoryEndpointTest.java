package com.dzc.webagent;

import com.dzc.webagent.chat.ChatService;
import com.dzc.webagent.entity.User;
import com.dzc.webagent.mapper.UserMapper;
import com.dzc.webagent.support.BaseIntegrationTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.agentscope.core.agui.model.AguiMessage;
import io.agentscope.core.agui.model.RunAgentInput;
import io.agentscope.core.event.AgentEndEvent;
import io.agentscope.core.event.ToolCallDeltaEvent;
import io.agentscope.core.event.ToolCallEndEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.event.ToolResultEndEvent;
import io.agentscope.core.event.ToolResultStartEvent;
import io.agentscope.core.event.ToolResultTextDeltaEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.message.ToolResultState;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import reactor.core.publisher.Flux;

import java.util.List;
import static com.dzc.webagent.entity.table.UserTableDef.USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 历史端点（GET /api/sessions/{id}/messages）：assistant 行带嵌套 toolCalls、块序列 blocks 与状态、思考起止字段。 */
class SessionHistoryEndpointTest extends BaseIntegrationTest {

    private static final String COOKIE = "webagent-token";

    @Autowired MockMvc mvc;
    @Autowired ChatService chatService;
    @Autowired UserMapper userMapper;
    private final ObjectMapper om = new ObjectMapper();

    @Test
    void messagesIncludeNestedToolCallsAndStatus() throws Exception {
        String cookieValue = registerAndGetCookie("history_t");
        // cookie 是 JWT 不是 userId：查真实用户 id 供 chatService.run 使用
        User user = userMapper.selectOneByCondition(USER.USERNAME.eq("history_t"));
        String sessionId = om.readTree(mvc.perform(post("/api/sessions")
                        .cookie(new Cookie(COOKIE, cookieValue))
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("data").get("id").asText();

        // 走真实链路跑一轮带工具调用的对话（HarnessAgent 模拟，AG-UI 映射走真实 processor）
        when(harnessAgent.streamEvents(anyList(), any())).thenReturn(Flux.just(
                new ToolCallStartEvent("r1", "call_1", "read_file"),
                new ToolCallDeltaEvent("r1", "call_1", "read_file", "{\"path\":\"a.md\"}"),
                new ToolCallEndEvent("r1", "call_1", "read_file"),
                new ToolResultStartEvent("r1", "call_1", "read_file"),
                new ToolResultTextDeltaEvent("r1", "call_1", "read_file", "文件内容"),
                new ToolResultEndEvent("r1", "call_1", "read_file", ToolResultState.SUCCESS),
                new TextBlockDeltaEvent("r1", "b1", "读完了"),
                new AgentEndEvent("r1")));
        chatService.run(user.getId(), RunAgentInput.builder()
                        .threadId(sessionId)
                        .runId("run-1")
                        .messages(List.of(AguiMessage.userMessage("m1", "读一下")))
                        .build())
                .collectList().block();

        MvcResult result = mvc.perform(get("/api/sessions/{id}/messages", sessionId)
                        .cookie(new Cookie(COOKIE, cookieValue)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode messages = om.readTree(result.getResponse().getContentAsString()).get("data");
        assertThat(messages.size()).isEqualTo(2);

        // user 行：无状态、无工具调用、无块
        assertThat(messages.get(0).get("role").asText()).isEqualTo("user");
        assertThat(messages.get(0).get("status").isNull()).isTrue();
        assertThat(messages.get(0).get("toolCalls").isNull()).isTrue();
        assertThat(messages.get(0).get("blocks").isNull()).isTrue();

        // assistant 行：状态 + 嵌套工具调用（seq 不外露）
        JsonNode assistant = messages.get(1);
        assertThat(assistant.get("status").asText()).isEqualTo("completed");
        JsonNode calls = assistant.get("toolCalls");
        assertThat(calls.isArray()).isTrue();
        assertThat(calls).hasSize(1);
        assertThat(calls.get(0).get("toolCallId").asText()).isEqualTo("call_1");
        assertThat(calls.get(0).get("toolName").asText()).isEqualTo("read_file");
        assertThat(calls.get(0).get("arguments").asText()).isEqualTo("{\"path\":\"a.md\"}");
        assertThat(calls.get(0).get("result").asText()).isEqualTo("文件内容");
        assertThat(calls.get(0).get("startedAt").isNull()).isFalse();
        assertThat(calls.get(0).get("endedAt").isNull()).isFalse();
        assertThat(calls.get(0).has("seq")).isFalse();

        // 块序列按出现顺序：工具调用块只带 toolCallId，正文块带全文；seq 同样不外露
        JsonNode blocks = assistant.get("blocks");
        assertThat(blocks.isArray()).isTrue();
        assertThat(blocks).hasSize(2);
        assertThat(blocks.get(0).get("kind").asText()).isEqualTo("tool");
        assertThat(blocks.get(0).get("toolCallId").asText()).isEqualTo("call_1");
        assertThat(blocks.get(0).get("text").isNull()).isTrue();
        assertThat(blocks.get(1).get("kind").asText()).isEqualTo("text");
        assertThat(blocks.get(1).get("text").asText()).isEqualTo("读完了");
        assertThat(blocks.get(1).get("toolCallId").isNull()).isTrue();
        assertThat(blocks.get(0).has("seq")).isFalse();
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
