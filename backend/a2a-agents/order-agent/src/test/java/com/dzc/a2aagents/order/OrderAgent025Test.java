package com.dzc.a2aagents.order;

import io.a2a.client.A2ACardResolver;
import io.a2a.client.A2AClient;
import io.a2a.http.JdkA2AHttpClient;
import io.a2a.spec.AgentCard;
import io.a2a.spec.Artifact;
import io.a2a.spec.EventKind;
import io.a2a.spec.JSONRPCError;
import io.a2a.spec.Message;
import io.a2a.spec.MessageSendConfiguration;
import io.a2a.spec.MessageSendParams;
import io.a2a.spec.SendMessageRequest;
import io.a2a.spec.SendMessageResponse;
import io.a2a.spec.SendStreamingMessageRequest;
import io.a2a.spec.StreamingEventKind;
import io.a2a.spec.Task;
import io.a2a.spec.TaskArtifactUpdateEvent;
import io.a2a.spec.TaskState;
import io.a2a.spec.TaskStatusUpdateEvent;
import io.a2a.spec.TextPart;
import io.a2a.util.Utils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** A2A 0.2.5 官方客户端回环：卡片、阻塞、流式、错误信封。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = {"a2a.protocol=0.2.5", "spring.ai.openai.api-key=local-test"})
class OrderAgent025Test {

    private static final String QUERY = "查询订单 1024";
    private static final ObjectMapper JSON = new ObjectMapper();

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
    void cardDeclaresA2a025() throws Exception {
        AgentCard card = new A2ACardResolver(new JdkA2AHttpClient(), baseUrl(), "/.well-known/agent.json")
                .getAgentCard();
        assertEquals("order-agent", card.name());
        assertEquals("0.2.5", card.protocolVersion());
        assertEquals(baseUrl() + "/a2a", card.url());
        assertTrue(card.capabilities().streaming());
        assertEquals("query_order", card.skills().getFirst().id());
    }

    @Test
    void blockingCallReturnsOnlyAnswerArtifact() throws Exception {
        AgentCard card = resolveCard();
        A2AClient client = new A2AClient(card);

        SendMessageResponse response = client.sendMessage(params(QUERY, true));

        Task task = assertInstanceOf(Task.class, response.getResult());
        assertEquals(TaskState.COMPLETED, task.getStatus().state());
        assertEquals(1, task.getArtifacts().size());
        Artifact artifact = task.getArtifacts().getFirst();
        assertEquals("answer", artifact.metadata().get("channel"));
        String text = ((TextPart) artifact.parts().getFirst()).getText();
        assertTrue(text.contains("蓝色书包"), text);
        assertFalse(text.contains("我来查一下"), text);
    }

    @Test
    void streamingCallSeparatesReasoningAndAnswer() throws Exception {
        AgentCard card = resolveCard();
        A2AClient client = new A2AClient(card);
        List<StreamingEventKind> events = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<JSONRPCError> error = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();

        // 官方 0.2.5 客户端在终态事件后取消 SSE future，会触发一次 failureHandler，属正常收尾。
        client.sendStreamingMessage(params(QUERY, false), events::add, remoteError -> {
            error.set(remoteError);
            done.countDown();
        }, () -> {
            failure.set(new IllegalStateException("流式连接提前关闭"));
            done.countDown();
        });

        assertTrue(done.await(15, TimeUnit.SECONDS), "流式调用未结束");
        assertNull(error.get(), () -> "远端返回错误: " + error.get());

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
                StreamingEventKind event = events.get(index);
                if (event instanceof TaskArtifactUpdateEvent update) {
                    Artifact artifact = update.getArtifact();
                    String channel = String.valueOf(artifact.metadata().get("channel"));
                    String artifactId = artifact.artifactId();
                    String previousId = artifactIds.putIfAbsent(channel, artifactId);
                    assertTrue(previousId == null || previousId.equals(artifactId), "通道 artifactId 必须固定");
                    boolean append = Boolean.TRUE.equals(update.isAppend());
                    assertEquals(started.containsKey(channel), append, "首块 append=false，后续 append=true");
                    started.put(channel, true);
                    assertFalse(lastChunkSeen.getOrDefault(channel, false), "lastChunk 之后不应再有分块");
                    if (Boolean.TRUE.equals(update.isLastChunk())) {
                        lastChunkSeen.put(channel, true);
                        lastChunkCounts.merge(channel, 1, Integer::sum);
                    }
                    String delta = ((TextPart) artifact.parts().getFirst()).getText();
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
                } else if (event instanceof TaskStatusUpdateEvent status) {
                    if (status.getStatus().state() == TaskState.COMPLETED) {
                        completed = status.isFinal();
                    }
                }
            }
        }
        assertTrue(completed, () -> "缺少 COMPLETED 终态, failure=" + failure.get());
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
    void emptyInputFailsTaskWithControlledMessage() throws Exception {
        A2AClient client = new A2AClient(resolveCard());
        SendMessageResponse response = client.sendMessage(params("   ", true));
        Task task = assertInstanceOf(Task.class, response.getResult());
        assertEquals(TaskState.FAILED, task.getStatus().state());
        assertNotNull(task.getStatus().message());
        String text = ((TextPart) task.getStatus().message().getParts().getFirst()).getText();
        assertTrue(text.contains("查询内容为空"), text);
    }

    @Test
    void rejectsUnknownMethodWithJsonRpcError() throws Exception {
        HttpResponse<String> response = post("{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"foo\",\"params\":{}}");
        assertEquals(200, response.statusCode());
        JsonNode envelope = JSON.readTree(response.body());
        assertEquals(7, envelope.get("id").asInt());
        assertEquals(-32601, envelope.at("/error/code").asInt());
        assertFalse(envelope.has("result"));
    }

    @Test
    void rejectsMalformedBody() throws Exception {
        HttpResponse<String> response = post("{not-json");
        assertEquals(200, response.statusCode());
        JsonNode envelope = JSON.readTree(response.body());
        assertEquals(-32700, envelope.at("/error/code").asInt());
        assertTrue(envelope.get("id").isNull());
    }

    @Test
    void unknownOrderArgumentReturnsControlledToolText() throws Exception {
        A2AClient client = new A2AClient(resolveCard());
        SendMessageResponse response = client.sendMessage(params("查询订单 9999", true));
        Task task = assertInstanceOf(Task.class, response.getResult());
        assertEquals(TaskState.COMPLETED, task.getStatus().state());
        String text = ((TextPart) task.getArtifacts().getFirst().parts().getFirst()).getText();
        assertTrue(text.contains("未查到订单"), text);
    }

    @Test
    void rejectsInvalidParamsWithControlledError() throws Exception {
        HttpResponse<String> response = post("{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"message/send\",\"params\":{}}");
        JsonNode envelope = JSON.readTree(response.body());
        assertEquals(5, envelope.get("id").asInt());
        assertEquals(-32602, envelope.at("/error/code").asInt());
        assertFalse(envelope.has("result"));
    }

    @Test
    void rejectsUnsupportedProtocolVersionHeader() throws Exception {
        String messageBody = Utils.OBJECT_MAPPER.writeValueAsString(
                new SendMessageRequest("v-1", params("查询订单 1024", true)));
        HttpResponse<String> response = post(messageBody, "0.3");
        assertEquals(200, response.statusCode());
        JsonNode envelope = JSON.readTree(response.body());
        assertEquals("v-1", envelope.get("id").asText());
        assertEquals(-32009, envelope.at("/error/code").asInt());
        assertFalse(envelope.has("result"));

        String streamBody = Utils.OBJECT_MAPPER.writeValueAsString(
                new SendStreamingMessageRequest("v-2", params("查询订单 1024", false)));
        HttpResponse<String> streamResponse = post(streamBody, "0.3");
        assertEquals(200, streamResponse.statusCode());
        assertTrue(streamResponse.headers().firstValue("Content-Type").orElse("").startsWith("text/event-stream"));
        String data = streamResponse.body().lines().filter(line -> line.startsWith("data:")).findFirst().orElseThrow()
                .substring("data:".length()).trim();
        JsonNode streamEnvelope = JSON.readTree(data);
        assertEquals("v-2", streamEnvelope.get("id").asText());
        assertEquals(-32009, streamEnvelope.at("/error/code").asInt());
        assertFalse(streamEnvelope.has("result"));
    }

    private AgentCard resolveCard() throws Exception {
        return new A2ACardResolver(new JdkA2AHttpClient(), baseUrl(), "/.well-known/agent.json").getAgentCard();
    }

    private MessageSendParams params(String text, boolean blocking) {
        Message message = new Message.Builder()
                .role(Message.Role.USER)
                .parts(new TextPart(text))
                .build();
        return new MessageSendParams.Builder()
                .message(message)
                .configuration(new MessageSendConfiguration.Builder()
                        .acceptedOutputModes(List.of("text/plain"))
                        .blocking(blocking)
                        .build())
                .build();
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + PORT;
    }

    private HttpResponse<String> post(String body) throws Exception {
        return post(body, null);
    }

    private HttpResponse<String> post(String body, String version) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl() + "/a2a"))
                .header("Content-Type", "application/json");
        if (version != null) {
            builder.header("A2A-Version", version);
        }
        HttpRequest request = builder.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
