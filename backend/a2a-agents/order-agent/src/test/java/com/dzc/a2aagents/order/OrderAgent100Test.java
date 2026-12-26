package com.dzc.a2aagents.order;

import com.google.gson.JsonParser;
import org.a2aproject.sdk.A2A;
import org.a2aproject.sdk.client.Client;
import org.a2aproject.sdk.client.ClientEvent;
import org.a2aproject.sdk.client.MessageEvent;
import org.a2aproject.sdk.client.TaskEvent;
import org.a2aproject.sdk.client.TaskUpdateEvent;
import org.a2aproject.sdk.client.config.ClientConfig;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransport;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransportConfigBuilder;
import org.a2aproject.sdk.spec.Artifact;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.Task;
import org.a2aproject.sdk.spec.TaskArtifactUpdateEvent;
import org.a2aproject.sdk.spec.TaskState;
import org.a2aproject.sdk.spec.TaskStatusUpdateEvent;
import org.a2aproject.sdk.spec.TextPart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** A2A 1.0 官方客户端回环：卡片、阻塞、流式、错误信封。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = {"a2a.protocol=1.0", "spring.ai.openai.api-key=local-test"})
class OrderAgent100Test {

    private static final String QUERY = "查询订单 1024";

    private static final int PORT = freePort();

    @DynamicPropertySource
    static void serverProperties(DynamicPropertyRegistry registry) {
        registry.add("server.port", () -> PORT);
        registry.add("a2a.public-url", () -> "http://127.0.0.1:" + PORT + "/a2a");
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException exception) {
            throw new IllegalStateException("无法分配测试端口", exception);
        }
    }

    @MockitoBean
    private ChatModel chatModel;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void setUp() {
        FakeOrderModel fake = new FakeOrderModel();
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> fake.call(invocation.<Prompt>getArgument(0)));
        when(chatModel.stream(any(Prompt.class))).thenAnswer(invocation -> fake.stream(invocation.<Prompt>getArgument(0)));
        when(chatModel.getOptions()).thenReturn(ToolCallingChatOptions.builder().build());
    }

    @Test
    void cardDeclaresA2a100() throws Exception {
        AgentCard card = A2A.getAgentCard(baseUrl());
        assertEquals("order-agent", card.name());
        assertEquals("1.0", card.supportedInterfaces().getFirst().protocolVersion());
        assertEquals("JSONRPC", card.supportedInterfaces().getFirst().protocolBinding());
        assertEquals(baseUrl() + "/a2a", card.supportedInterfaces().getFirst().url());
        assertTrue(card.capabilities().streaming());
        assertEquals("query_order", card.skills().getFirst().id());
    }

    @Test
    void blockingCallReturnsOnlyAnswerArtifact() throws Exception {
        List<ClientEvent> events = new ArrayList<>();
        Client client = buildClient(false, events, new AtomicReference<>());

        client.sendMessage(A2A.toUserMessage(QUERY));

        Task task = firstTask(events);
        assertEquals(TaskState.TASK_STATE_COMPLETED, task.status().state());
        assertEquals(1, task.artifacts().size());
        Artifact artifact = task.artifacts().getFirst();
        assertEquals("answer", artifact.metadata().get("channel"));
        String text = ((TextPart) artifact.parts().getFirst()).text();
        assertTrue(text.contains("蓝色书包"), text);
        assertFalse(text.contains("我来查一下"), text);
    }

    @Test
    void streamingCallSeparatesReasoningAndAnswer() throws Exception {
        List<ClientEvent> events = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Client client = Client.builder(A2A.getAgentCard(baseUrl()))
                .withTransport(JSONRPCTransport.class, new JSONRPCTransportConfigBuilder())
                .clientConfig(new ClientConfig.Builder()
                        .setStreaming(true)
                        .setAcceptedOutputModes(List.of("text/plain"))
                        .build())
                .streamingErrorHandler(error -> {
                    failure.set(error);
                    done.countDown();
                })
                .addConsumer((event, card) -> {
                    events.add(event);
                    if (event instanceof TaskUpdateEvent update
                            && update.getUpdateEvent() instanceof TaskStatusUpdateEvent status
                            && status.isFinal()) {
                        done.countDown();
                    } else if (event instanceof TaskEvent taskEvent && taskEvent.getTask().status().state().isFinal()) {
                        done.countDown();
                    }
                })
                .build();

        client.sendMessage(A2A.toUserMessage(QUERY));

        assertTrue(done.await(15, TimeUnit.SECONDS), "流式调用未结束");
        assertNull(failure.get(), () -> "流式失败: " + failure.get());

        Map<String, String> artifactIds = new HashMap<>();
        Map<String, Boolean> started = new HashMap<>();
        Map<String, Boolean> lastChunkSeen = new HashMap<>();
        Map<String, Integer> lastChunkCounts = new HashMap<>();
        StringBuilder reasoning = new StringBuilder();
        StringBuilder answer = new StringBuilder();
        int reasoningChunks = 0;
        int answerChunks = 0;
        int reasoningFirstAt = Integer.MAX_VALUE;
        int answerFirstAt = Integer.MAX_VALUE;
        boolean completed = false;
        synchronized (events) {
            for (int index = 0; index < events.size(); index++) {
                if (!(events.get(index) instanceof TaskUpdateEvent update)) {
                    continue;
                }
                if (update.getUpdateEvent() instanceof TaskArtifactUpdateEvent artifactUpdate) {
                    Artifact artifact = artifactUpdate.artifact();
                    String channel = String.valueOf(artifact.metadata().get("channel"));
                    String previousId = artifactIds.putIfAbsent(channel, artifact.artifactId());
                    assertTrue(previousId == null || previousId.equals(artifact.artifactId()), "通道 artifactId 必须固定");
                    boolean append = Boolean.TRUE.equals(artifactUpdate.append());
                    assertEquals(started.containsKey(channel), append, "首块 append=false，后续 append=true");
                    started.put(channel, true);
                    assertFalse(lastChunkSeen.getOrDefault(channel, false), "lastChunk 之后不应再有分块");
                    if (Boolean.TRUE.equals(artifactUpdate.lastChunk())) {
                        lastChunkSeen.put(channel, true);
                        lastChunkCounts.merge(channel, 1, Integer::sum);
                    }
                    String delta = ((TextPart) artifact.parts().getFirst()).text();
                    if ("reasoning".equals(channel)) {
                        reasoning.append(delta);
                        reasoningChunks++;
                        reasoningFirstAt = Math.min(reasoningFirstAt, index);
                    } else {
                        assertEquals("answer", channel);
                        answer.append(delta);
                        answerChunks++;
                        answerFirstAt = Math.min(answerFirstAt, index);
                    }
                } else if (update.getUpdateEvent() instanceof TaskStatusUpdateEvent status) {
                    if (status.status().state() == TaskState.TASK_STATE_COMPLETED) {
                        completed = status.isFinal();
                    }
                }
            }
        }
        assertTrue(completed, "缺少 COMPLETED 终态");
        assertEquals(1, lastChunkCounts.getOrDefault("reasoning", 0), "reasoning 通道应恰好一个 lastChunk=true");
        assertEquals(1, lastChunkCounts.getOrDefault("answer", 0), "answer 通道应恰好一个 lastChunk=true");
        assertTrue(lastChunkSeen.getOrDefault("reasoning", false), "reasoning 缺少 lastChunk=true");
        assertTrue(lastChunkSeen.getOrDefault("answer", false), "answer 缺少 lastChunk=true");
        assertTrue(reasoningChunks >= 1, "思考分块数=" + reasoningChunks);
        assertTrue(answerChunks >= 2, "回答分块数=" + answerChunks);
        assertTrue(reasoningFirstAt < answerFirstAt, "思考应先于正文到达");
        assertTrue(reasoning.toString().contains("先调用订单查询工具"), reasoning.toString());
        assertTrue(answer.toString().contains("蓝色书包"), answer.toString());
        assertFalse(answer.toString().contains("我来查一下"), answer.toString());
    }

    @Test
    void rejectsUnknownMethodAndMalformedBody() throws Exception {
        HttpResponse<String> unknown = post("{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"foo\",\"params\":{}}",
                "1.0");
        assertEquals(-32601, JsonParser.parseString(unknown.body()).getAsJsonObject()
                .getAsJsonObject("error").get("code").getAsInt());
        HttpResponse<String> malformed = post("{not-json", "1.0");
        assertEquals(-32700, JsonParser.parseString(malformed.body()).getAsJsonObject()
                .getAsJsonObject("error").get("code").getAsInt());
    }

    @Test
    void rejectsUnsupportedProtocolVersionHeader() throws Exception {
        String body = """
                {"jsonrpc":"2.0","id":"v-1","method":"SendMessage",
                 "params":{"message":{"role":"ROLE_USER","messageId":"m-1",
                 "parts":[{"kind":"text","text":"查询订单 1024"}]}}}
                """;
        HttpResponse<String> response = post(body, "0.3");
        assertEquals(200, response.statusCode());
        com.google.gson.JsonObject envelope = JsonParser.parseString(response.body()).getAsJsonObject();
        assertEquals("v-1", envelope.get("id").getAsString());
        assertEquals(-32009, envelope.getAsJsonObject("error").get("code").getAsInt());
        assertFalse(envelope.has("result"));
    }

    @Test
    void unknownOrderArgumentReturnsControlledToolText() throws Exception {
        List<ClientEvent> events = new ArrayList<>();
        Client client = buildClient(false, events, new AtomicReference<>());
        client.sendMessage(A2A.toUserMessage("查询订单 9999"));
        Task task = firstTask(events);
        assertEquals(TaskState.TASK_STATE_COMPLETED, task.status().state());
        String text = ((TextPart) task.artifacts().getFirst().parts().getFirst()).text();
        assertTrue(text.contains("未查到订单"), text);
    }

    @Test
    void rejectsInvalidParamsWithControlledError() throws Exception {
        HttpResponse<String> response = post("{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"SendMessage\",\"params\":{}}",
                "1.0");
        assertEquals(200, response.statusCode());
        com.google.gson.JsonObject envelope = JsonParser.parseString(response.body()).getAsJsonObject();
        assertEquals(5, envelope.get("id").getAsInt());
        assertEquals(-32602, envelope.getAsJsonObject("error").get("code").getAsInt());
        assertFalse(envelope.has("result"));
    }

    private Client buildClient(boolean streaming, List<ClientEvent> events, AtomicReference<Throwable> failure)
            throws Exception {
        return Client.builder(A2A.getAgentCard(baseUrl()))
                .withTransport(JSONRPCTransport.class, new JSONRPCTransportConfigBuilder())
                .clientConfig(new ClientConfig.Builder()
                        .setStreaming(streaming)
                        .setAcceptedOutputModes(List.of("text/plain"))
                        .build())
                .streamingErrorHandler(failure::set)
                .addConsumer((event, card) -> events.add(event))
                .build();
    }

    private static Task firstTask(List<ClientEvent> events) {
        for (ClientEvent event : events) {
            if (event instanceof TaskEvent taskEvent) {
                return taskEvent.getTask();
            }
            if (event instanceof TaskUpdateEvent update) {
                return update.getTask();
            }
            if (event instanceof MessageEvent) {
                throw new AssertionError("阻塞调用应返回任务，不应返回消息");
            }
        }
        throw new AssertionError("未收到任务事件: " + events);
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + PORT;
    }

    private HttpResponse<String> post(String body, String version) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl() + "/a2a"))
                .header("Content-Type", "application/json")
                .header("A2A-Version", version)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
