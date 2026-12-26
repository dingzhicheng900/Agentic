package com.dzc.mastercontrol.controller;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.ai.openai.api-key=local-test")
@AutoConfigureMockMvc
class GraphControllerTest {

    private static final JsonMapper JSON = JsonMapper.shared();
    private static final List<JsonNode> requests = new CopyOnWriteArrayList<>();
    private static final Queue<Function<JsonNode, Map<String, Object>>> replies = new ConcurrentLinkedQueue<>();
    private static HttpServer model;

    @Autowired
    private MockMvc mvc;

    // 只替换远端模型响应。实际经过 Spring AI 客户端、ToolCallLoop 和唯一的委派工具。
    @DynamicPropertySource
    static void startModel(DynamicPropertyRegistry properties) throws IOException {
        model = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        model.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                JsonNode request = JSON.readTree(exchange.getRequestBody());
                requests.add(request);
                Function<JsonNode, Map<String, Object>> reply = replies.poll();
                if (reply == null) {
                    exchange.sendResponseHeaders(400, -1);
                    return;
                }
                Map<String, Object> message = reply.apply(request);
                String finish = message.containsKey("tool_calls") ? "tool_calls" : "stop";
                byte[] response = JSON.writeValueAsBytes(Map.of(
                        "id", "test", "object", "chat.completion", "created", 1, "model", "test",
                        "choices", List.of(Map.of("index", 0, "message", message, "finish_reason", finish))));
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        model.start();
        properties.add("OPENAI_MODEL", () -> "test-chat-model");
        properties.add("spring.ai.openai.base-url", () -> "http://127.0.0.1:" + model.getAddress().getPort() + "/v1");
    }

    @AfterAll
    static void stopModel() {
        model.stop(0);
    }

    @BeforeEach
    void reset() {
        replies.clear();
        requests.clear();
    }

    @ParameterizedTest
    @CsvSource({"1024,SF073921,正在派送", "2048,YT006518,分拨中心"})
    void delegatesOrderThenExpress(String order, String tracking, String expected) throws Exception {
        replies.add(request -> delegate("order", order));
        // 只从上一轮工具回包读取编号，测试的期望值不能成为下游入参。
        replies.add(request -> {
            Matcher match = Pattern.compile("运单号 ([A-Z]+[0-9]+)").matcher(lastMessage(request));
            return match.find() ? delegate("express", match.group(1)) : answer("缺少运单号");
        });
        run("请查询订单 " + order + " 的物流");

        assertThat(requests).hasSize(3);
        JsonNode tools = requests.getFirst().get("tools");
        assertThat(tools.size()).isOne();
        assertThat(tools.at("/0/function/name").asString()).isEqualTo("a2a_delegate");
        assertThat(requests.getFirst().toString()).doesNotContain(tracking);
        assertThat(lastMessage(requests.get(1))).contains(tracking);
        assertThat(lastMessage(requests.get(2))).contains(tracking, expected);
    }

    @Test
    void canQueryMeetingRoomWithoutOrder() throws Exception {
        replies.add(request -> delegate("meeting-room", "10"));
        run("10 人能用哪个会议室？");
        assertThat(requests).hasSize(2);
        assertThat(lastMessage(requests.get(1))).contains("竹厅").doesNotContain("松厅");
    }

    @Test
    void canAnswerWithoutDelegating() throws Exception {
        run("你好");
        assertThat(requests).hasSize(1);
        assertThat(requests.getFirst().get("model").asString()).isEqualTo("test-chat-model");
    }

    @Test
    void reportsUnknownOrderWithoutInventingTrackingNumber() throws Exception {
        replies.add(request -> delegate("order", "9999"));
        run("查询订单 9999");
        assertThat(lastMessage(requests.get(1))).contains("未查到订单").doesNotContain("运单号");
    }

    @Test
    void returnsProblemWithRunIdWhenModelFails() throws Exception {
        // 不预置回复，让模拟模型返回 HTTP 400，触发总控执行异常。
        mvc.perform(post("/api/graph/run").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"question":"你好"}
                                """))
                .andExpect(status().isBadGateway())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(502))
                .andExpect(jsonPath("$.detail").value("总控执行失败，请检查模型配置或工具调用。"))
                .andExpect(jsonPath("$.runId").isNotEmpty());
    }

    @Test
    void rejectsEmptyInputBeforeCallingModel() throws Exception {
        mvc.perform(post("/api/graph/run").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        assertThat(requests).isEmpty();
    }

    private Map<String, Object> delegate(String agent, String task) {
        String args = JSON.writeValueAsString(Map.of("agent", agent, "task", task));
        Map<String, String> function = Map.of("name", "a2a_delegate", "arguments", args);
        return Map.of("role", "assistant", "tool_calls", List.of(
                Map.of("id", "call_" + agent, "type", "function", "function", function)));
    }

    private Map<String, Object> answer(String text) {
        return Map.of("role", "assistant", "content", text);
    }

    private void run(String question) throws Exception {
        replies.add(request -> answer("模拟答复"));
        mvc.perform(post("/api/graph/run").contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsBytes(Map.of("question", question))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runId").isNotEmpty())
                .andExpect(jsonPath("$.answer").value("模拟答复"));
    }

    private String lastMessage(JsonNode request) {
        JsonNode messages = request.get("messages");
        JsonNode last = messages.get(messages.size() - 1);
        return "tool".equals(last.get("role").asString()) ? last.get("content").asString() : "";
    }
}
