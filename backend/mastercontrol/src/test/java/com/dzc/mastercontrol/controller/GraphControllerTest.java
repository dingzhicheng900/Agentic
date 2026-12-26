package com.dzc.mastercontrol.controller;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.dzc.mastercontrol.a2a.NacosAgentCatalog;
import com.dzc.mastercontrol.a2a.RemoteAgentException;
import com.dzc.mastercontrol.a2a.RemoteAgentRegistry;
import com.dzc.mastercontrol.a2a.RemoteChunk;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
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

    @MockitoBean
    private RemoteAgentRegistry remoteAgents;

    @MockitoBean
    private NacosAgentCatalog nacosAgentCatalog;

    // 只替换远端模型响应。实际经过 Spring AI 客户端、ToolCallLoop、唯一委派工具和进度事件拦截器。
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
                if (request.has("stream") && request.get("stream").asBoolean()) {
                    writeStreamingReply(exchange, message);
                } else {
                    writeBlockingReply(exchange, message);
                }
            }
        });
        model.start();
        properties.add("OPENAI_MODEL", () -> "test-chat-model");
        properties.add("spring.ai.openai.base-url", () -> "http://127.0.0.1:" + model.getAddress().getPort() + "/v1");
    }

    private static void writeBlockingReply(com.sun.net.httpserver.HttpExchange exchange, Map<String, Object> message)
            throws IOException {
        String finish = message.containsKey("tool_calls") ? "tool_calls" : "stop";
        byte[] response = JSON.writeValueAsBytes(Map.of(
                "id", "test", "object", "chat.completion", "created", 1, "model", "test",
                "choices", List.of(Map.of("index", 0, "message", message, "finish_reason", finish))));
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, response.length);
        exchange.getResponseBody().write(response);
    }

    private static void writeStreamingReply(com.sun.net.httpserver.HttpExchange exchange, Map<String, Object> message)
            throws IOException {
        boolean toolCall = message.containsKey("tool_calls");
        StringBuilder body = new StringBuilder();
        if (toolCall) {
            Map<String, Object> delta = Map.of("role", "assistant", "tool_calls", toolCallsWithIndex(message));
            body.append(sseChunk(delta, "tool_calls"));
        } else {
            body.append(sseChunk(Map.of("role", "assistant", "content", String.valueOf(message.get("content"))), "stop"));
        }
        body.append("data: [DONE]\n\n");
        byte[] response = body.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
        exchange.sendResponseHeaders(200, response.length);
        exchange.getResponseBody().write(response);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> toolCallsWithIndex(Map<String, Object> message) {
        List<Map<String, Object>> raw = (List<Map<String, Object>>) message.get("tool_calls");
        List<Map<String, Object>> indexed = new ArrayList<>();
        for (int index = 0; index < raw.size(); index++) {
            Map<String, Object> call = raw.get(index);
            indexed.add(Map.of("index", index, "id", call.get("id"), "type", call.get("type"),
                    "function", call.get("function")));
        }
        return indexed;
    }

    private static String sseChunk(Map<String, Object> delta, String finishReason) {
        Map<String, Object> chunk = Map.of(
                "id", "test", "object", "chat.completion.chunk", "created", 1, "model", "test",
                "choices", List.of(Map.of("index", 0, "delta", delta, "finish_reason", finishReason)));
        return "data: " + JSON.writeValueAsString(chunk) + "\n\n";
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
        replies.add(request -> delegate("order-agent", order));
        // 只从上一轮工具回包读取编号，测试的期望值不能成为下游入参。
        replies.add(request -> {
            Matcher match = Pattern.compile("运单号 ([A-Z]+[0-9]+)").matcher(lastMessage(request));
            return match.find() ? delegate("express-agent", match.group(1)) : answer("缺少运单号");
        });
        when(remoteAgents.ask(eq("order-agent"), eq(order), any())).thenReturn("订单 " + order + "，商品为蓝色书包，运单号 " + tracking + "。");
        when(remoteAgents.ask(eq("express-agent"), eq(tracking), any())).thenReturn("运单 " + tracking + " " + expected + "。");

        run("请查询订单 " + order + " 的物流");

        assertThat(requests).hasSize(3);
        JsonNode tools = requests.getFirst().get("tools");
        assertThat(tools.size()).isOne();
        assertThat(tools.at("/0/function/name").asString()).isEqualTo("a2a_delegate");
        assertThat(requests.getFirst().toString()).doesNotContain(tracking);
        assertThat(lastMessage(requests.get(1))).contains(tracking);
        assertThat(lastMessage(requests.get(2))).contains(tracking, expected);
        verify(remoteAgents).ask(eq("order-agent"), eq(order), any());
        verify(remoteAgents).ask(eq("express-agent"), eq(tracking), any());
    }

    @Test
    void canQueryMeetingRoomWithoutOrder() throws Exception {
        replies.add(request -> delegate("meeting-room-agent", "10"));
        when(remoteAgents.ask(eq("meeting-room-agent"), eq("10"), any())).thenReturn("竹厅可容纳 12 人。未查询具体时段。");
        run("10 人能用哪个会议室？");
        assertThat(requests).hasSize(2);
        assertThat(lastMessage(requests.get(1))).contains("竹厅").doesNotContain("松厅");
    }

    @Test
    void canAnswerWithoutDelegating() throws Exception {
        run("你好");
        assertThat(requests).hasSize(1);
        assertThat(requests.getFirst().get("model").asString()).isEqualTo("test-chat-model");
        verify(remoteAgents, never()).ask(anyString(), anyString(), any());
    }

    @Test
    void reportsUnknownOrderWithoutInventingTrackingNumber() throws Exception {
        replies.add(request -> delegate("order-agent", "9999"));
        when(remoteAgents.ask(eq("order-agent"), eq("9999"), any())).thenReturn("未查到订单，请核对订单号。");
        run("查询订单 9999");
        assertThat(lastMessage(requests.get(1))).contains("未查到订单").doesNotContain("运单号");
    }

    @Test
    void remoteFailureReturnsControlledTextToModel() throws Exception {
        replies.add(request -> delegate("order-agent", "1024"));
        when(remoteAgents.ask(eq("order-agent"), eq("1024"), any()))
                .thenThrow(new RemoteAgentException("远端智能体调用失败"));
        run("查询订单 1024");
        assertThat(lastMessage(requests.get(1))).contains("远端智能体调用失败");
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
        mvc.perform(post("/api/graph/stream").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        assertThat(requests).isEmpty();
    }

    @Test
    void streamsProgressThenDoneEvent() throws Exception {
        replies.add(request -> delegate("order-agent", "1024"));
        replies.add(request -> answer("订单 1024 的物流正在派送。"));
        doAnswer(invocation -> {
            Consumer<RemoteChunk> progress = invocation.getArgument(2);
            progress.accept(new RemoteChunk("reasoning", "先查订单"));
            progress.accept(new RemoteChunk("answer", "订单 1024，蓝色书包"));
            return "订单 1024，蓝色书包";
        }).when(remoteAgents).ask(eq("order-agent"), eq("1024"), any());

        MvcResult asyncResult = mvc.perform(post("/api/graph/stream").contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsBytes(Map.of("question", "请查询订单 1024 的物流"))))
                .andExpect(request().asyncStarted())
                .andReturn();
        MvcResult result = mvc.perform(asyncDispatch(asyncResult)).andExpect(status().isOk()).andReturn();
        String body = result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        List<SseFrame> frames = sseFrames(body);

        List<SseFrame> progressFrames = frames.stream().filter(frame -> "a2a.progress".equals(frame.event())).toList();
        assertThat(progressFrames).hasSize(2);
        JsonNode first = JSON.readTree(progressFrames.get(0).data());
        assertThat(first.get("agent").asString()).isEqualTo("order-agent");
        assertThat(first.get("channel").asString()).isEqualTo("reasoning");
        assertThat(first.get("delta").asString()).isEqualTo("先查订单");
        JsonNode second = JSON.readTree(progressFrames.get(1).data());
        assertThat(second.get("channel").asString()).isEqualTo("answer");
        assertThat(second.get("delta").asString()).isEqualTo("订单 1024，蓝色书包");

        SseFrame done = frames.stream().filter(frame -> "done".equals(frame.event())).findFirst().orElseThrow();
        JsonNode doneData = JSON.readTree(done.data());
        assertThat(doneData.get("runId").asString()).isNotBlank();
        assertThat(doneData.get("status").asString()).isEqualTo("COMPLETED");
        assertThat(doneData.get("answer").asString()).isEqualTo("订单 1024 的物流正在派送。");
        assertThat(frames.stream().noneMatch(frame -> "error".equals(frame.event()))).isTrue();
    }

    @Test
    void streamsErrorEventWithRunIdWhenModelFails() throws Exception {
        MvcResult asyncResult = mvc.perform(post("/api/graph/stream").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"question":"你好"}
                                """))
                .andExpect(request().asyncStarted())
                .andReturn();
        MvcResult result = mvc.perform(asyncDispatch(asyncResult)).andExpect(status().isOk()).andReturn();
        List<SseFrame> frames = sseFrames(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        SseFrame error = frames.stream().filter(frame -> "error".equals(frame.event())).findFirst().orElseThrow();
        JsonNode data = JSON.readTree(error.data());
        assertThat(data.get("runId").asString()).isNotBlank();
        assertThat(data.get("status").asString()).isEqualTo("FAILED");
        assertThat(data.get("detail").asString()).isEqualTo("总控执行失败，请检查模型配置或工具调用。");
        assertThat(frames.stream().noneMatch(frame -> "done".equals(frame.event()))).isTrue();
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

    private record SseFrame(String event, String data) {
    }

    private static List<SseFrame> sseFrames(String body) {
        List<SseFrame> frames = new ArrayList<>();
        for (String block : body.split("\n\n")) {
            String event = null;
            StringBuilder data = new StringBuilder();
            for (String line : block.split("\n")) {
                if (line.startsWith("event:")) {
                    event = line.substring("event:".length()).trim();
                } else if (line.startsWith("data:")) {
                    if (!data.isEmpty()) {
                        data.append('\n');
                    }
                    data.append(line.substring("data:".length()).trim());
                }
            }
            if (event != null && !data.isEmpty()) {
                frames.add(new SseFrame(event, data.toString()));
            }
        }
        return frames;
    }
}
