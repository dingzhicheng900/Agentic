package com.dzc.expressagent;

import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.ai.AiFactory;
import com.alibaba.nacos.api.ai.AiService;
import com.alibaba.nacos.api.ai.model.a2a.AgentCardDetailInfo;
import com.alibaba.nacos.api.exception.NacosException;
import com.dzc.a2a.nacos.config.NacosRegistryProperties;
import com.dzc.a2a.nacos.registry.NacosRegistry;
import com.dzc.expressagent.config.ExpressAgentConfig;
import com.dzc.expressagent.express.ExpressTools;
import com.dzc.expressagent.express.service.TrajectoryService;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.a2aproject.sdk.client.http.JdkA2AHttpClient;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransport;
import org.a2aproject.sdk.spec.A2AErrorCodes;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.a2aproject.sdk.spec.EventKind;
import org.a2aproject.sdk.spec.Message;
import org.a2aproject.sdk.spec.MessageSendConfiguration;
import org.a2aproject.sdk.spec.MessageSendParams;
import org.a2aproject.sdk.spec.Part;
import org.a2aproject.sdk.spec.StreamingEventKind;
import org.a2aproject.sdk.spec.Task;
import org.a2aproject.sdk.spec.TaskArtifactUpdateEvent;
import org.a2aproject.sdk.spec.TaskState;
import org.a2aproject.sdk.spec.TaskStatusUpdateEvent;
import org.a2aproject.sdk.spec.TextPart;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.messages.part.ReasoningPart;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Flux;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/** 假模型 + 本机随机端口：回环验证卡片发现、SendMessage 任务路径与 JSON-RPC 错误信封。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "logging.level.org.a2aproject.sdk=DEBUG",
                "spring.ai.openai.api-key=test-key",
                "a2a.nacos.server-addr=",
                "spring.sql.init.mode=never"
        })
class A2aEndpointTest {

    private static final String QUERY = "SF1234567890 到哪了？";
    private static final String AGENT_ID = "express-agent";
    private static final String AGENT_CARD_PATH = "/agents/" + AGENT_ID + "/.well-known/agent-card.json";
    private static final String A2A_PATH = "/agents/" + AGENT_ID + "/a2a";

    @LocalServerPort
    private int port;

    /** 替换自动配置的 OpenAI 模型，测试不连真实端点。 */
    @MockitoBean
    private ChatModel chatModel;

    /** 替换轨迹服务，测试不连数据库；行为委托给与种子数据一致的 TrajectoryFixture。 */
    @MockitoBean
    private TrajectoryService trajectoryService;

    @Autowired
    private ExpressTools expressTools;

    private HttpClient http;

    @BeforeEach
    void setUp() {
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        TrajectoryService fixtureService = new TrajectoryFixture().service();
        when(trajectoryService.describe(anyString()))
                .thenAnswer(invocation -> fixtureService.describe(invocation.getArgument(0)));
        var scripted = new ToolLoopChatModel(expressTools);
        when(chatModel.call(any(Prompt.class)))
                .thenAnswer(invocation -> scripted.call(invocation.getArgument(0, Prompt.class)));
        when(chatModel.stream(any(Prompt.class)))
                .thenAnswer(invocation -> scripted.stream(invocation.getArgument(0, Prompt.class)));
        // ChatClient 组装请求时会读模型选项并 mutate；必须给 ToolCallingChatOptions，否则流式工具 advisor 不接管
        when(chatModel.getOptions()).thenReturn(ToolCallingChatOptions.builder().build());
    }

    @AfterEach
    void tearDown() {
        http.close();
    }

    @Test
    void cardDeclaresA2a10Jsonrpc() throws Exception {
        JsonObject card = JsonParser.parseString(get(AGENT_CARD_PATH)).getAsJsonObject();
        assertEquals("express-agent", card.get("name").getAsString());
        JsonObject iface = card.getAsJsonArray("supportedInterfaces").get(0).getAsJsonObject();
        assertEquals("1.0", iface.get("protocolVersion").getAsString());
        assertEquals("JSONRPC", iface.get("protocolBinding").getAsString());
        assertTrue(card.getAsJsonObject("capabilities").get("streaming").getAsBoolean());
        assertEquals("query_express", card.getAsJsonArray("skills").get(0).getAsJsonObject().get("id").getAsString());
    }

    @Test
    void sdkClientRoundTripCompletesTask() throws Exception {
        var transport = new JSONRPCTransport(new JdkA2AHttpClient(http), null,
                new AgentInterface("JSONRPC", endpointUrl(), null, "1.0"), List.of());
        var message = Message.builder().role(Message.Role.ROLE_USER).parts(new TextPart(QUERY)).build();
        var params = MessageSendParams.builder().message(message)
                .configuration(MessageSendConfiguration.builder()
                        .acceptedOutputModes(List.of("text/plain")).returnImmediately(false).build())
                .build();

        EventKind result = transport.sendMessage(params, null);

        var task = assertInstanceOf(Task.class, result);
        assertEquals(TaskState.TASK_STATE_COMPLETED, task.status().state());
        assertFalse(task.id() == null || task.id().isBlank());
        assertFalse(task.contextId() == null || task.contextId().isBlank());
        assertEquals(1, task.artifacts().size());
        String text = ((TextPart) task.artifacts().getFirst().parts().getFirst()).text();
        // 回答里出现承运方与签收状态，说明 @Tool 真的走了轨迹查询服务
        assertTrue(text.contains("顺丰速运"), text);
        assertTrue(text.contains("已签收"), text);
    }

    @Test
    void sdkClientStreamingRoundTripCompletesTask() throws Exception {
        var transport = new JSONRPCTransport(new JdkA2AHttpClient(http), null,
                new AgentInterface("JSONRPC", endpointUrl(), null, "1.0"), List.of());
        var message = Message.builder().role(Message.Role.ROLE_USER).parts(new TextPart(QUERY)).build();
        var params = MessageSendParams.builder().message(message)
                .configuration(MessageSendConfiguration.builder()
                        .acceptedOutputModes(List.of("text/plain")).returnImmediately(false).build())
                .build();
        List<StreamingEventKind> events = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();

        transport.sendMessageStreaming(params, events::add, error -> {
            failure.set(error);
            done.countDown();
        }, null);

        assertTrue(done.await(10, TimeUnit.SECONDS), "流式调用未结束");
        assertNull(failure.get(), () -> "流式调用失败: " + failure.get());
        StringBuilder answer = new StringBuilder();
        StringBuilder reasoning = new StringBuilder();
        int answerChunks = 0;
        int reasoningChunks = 0;
        boolean completed = false;
        synchronized (events) {
            for (StreamingEventKind event : events) {
                if (event instanceof TaskArtifactUpdateEvent update) {
                    Map<String, Object> metadata = update.artifact().metadata();
                    String channel = metadata == null ? null : String.valueOf(metadata.get("channel"));
                    for (Part<?> part : update.artifact().parts()) {
                        if (part instanceof TextPart textPart) {
                            if ("reasoning".equals(channel)) {
                                reasoning.append(textPart.text());
                            } else {
                                answer.append(textPart.text());
                            }
                        }
                    }
                    if ("reasoning".equals(channel)) {
                        reasoningChunks++;
                    } else {
                        answerChunks++;
                    }
                } else if (event instanceof TaskStatusUpdateEvent status
                        && status.status().state() == TaskState.TASK_STATE_COMPLETED) {
                    completed = true;
                }
            }
        }
        assertTrue(answerChunks >= 2, "回答分块数=" + answerChunks);
        assertTrue(reasoningChunks >= 1, "思考分块数=" + reasoningChunks);
        assertTrue(completed, "缺少 COMPLETED 终态: " + events);
        assertTrue(reasoning.toString().contains("先调用轨迹查询工具"), reasoning.toString());
        String text = answer.toString();
        assertTrue(text.contains("顺丰速运"), text);
        assertTrue(text.contains("已签收"), text);
        assertFalse(text.contains("先调用轨迹查询工具"), "思考不应混进回答通道: " + text);
    }

    @Test
    void rawJsonRpcSendStreamingMessageReturnsSseEvents() throws Exception {
        String body = """
                {"jsonrpc":"2.0","id":"stream-1","method":"SendStreamingMessage",
                 "params":{"message":{"role":"ROLE_USER","messageId":"m-1",
                 "parts":[{"kind":"text","text":"SF1234567890 到哪了？"}]}}}
                """;
        HttpResponse<String> response = post(A2A_PATH, body);
        assertEquals(200, response.statusCode(), response.body());
        assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("text/event-stream"),
                response.headers().firstValue("Content-Type").orElse(""));

        StringBuilder answer = new StringBuilder();
        StringBuilder reasoning = new StringBuilder();
        int frames = 0;
        int answerChunks = 0;
        int reasoningChunks = 0;
        Map<String, Boolean> startedArtifacts = new HashMap<>();
        boolean completed = false;
        for (String data : sseDataFrames(response.body())) {
            frames++;
            JsonObject envelope = JsonParser.parseString(data).getAsJsonObject();
            assertEquals("2.0", envelope.get("jsonrpc").getAsString(), data);
            assertEquals("stream-1", envelope.get("id").getAsString(), data);
            assertFalse(envelope.has("error"), data);
            JsonObject result = envelope.getAsJsonObject("result");
            if (result.has("artifactUpdate")) {
                JsonObject update = result.getAsJsonObject("artifactUpdate");
                JsonObject artifact = update.getAsJsonObject("artifact");
                String artifactId = artifact.get("artifactId").getAsString();
                String channel = artifact.getAsJsonObject("metadata").get("channel").getAsString();
                String text = artifact.getAsJsonArray("parts").get(0).getAsJsonObject()
                        .get("text").getAsString();
                boolean append = update.get("append").getAsBoolean();
                assertEquals(startedArtifacts.containsKey(artifactId), append,
                        "每个 artifact 首块 append=false，后续 append=true: " + data);
                startedArtifacts.put(artifactId, true);
                if ("reasoning".equals(channel)) {
                    reasoning.append(text);
                    reasoningChunks++;
                } else {
                    assertEquals("answer", channel, data);
                    answer.append(text);
                    answerChunks++;
                }
            } else if (result.has("statusUpdate")) {
                JsonObject status = result.getAsJsonObject("statusUpdate").getAsJsonObject("status");
                if ("TASK_STATE_COMPLETED".equals(status.get("state").getAsString())) {
                    completed = true;
                }
            }
        }
        assertTrue(frames >= 5, "响应帧数=" + frames + " 响应体=" + response.body());
        assertTrue(answerChunks >= 2, "回答分块数=" + answerChunks);
        assertTrue(reasoningChunks >= 1, "思考分块数=" + reasoningChunks);
        assertTrue(completed, "缺少 COMPLETED 终态: " + response.body());
        assertTrue(reasoning.toString().contains("先调用轨迹查询工具"), reasoning.toString());
        String text = answer.toString();
        assertTrue(text.contains("顺丰速运"), text);
        assertTrue(text.contains("已签收"), text);
    }

    @Test
    void rejectsStreamingInvalidParamsWithSseErrorEvent() throws Exception {
        HttpResponse<String> response = post(A2A_PATH,
                "{\"jsonrpc\":\"2.0\",\"id\":\"stream-err\",\"method\":\"SendStreamingMessage\",\"params\":{}}");
        assertEquals(200, response.statusCode(), response.body());
        assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("text/event-stream"));
        List<String> frames = sseDataFrames(response.body());
        assertEquals(1, frames.size(), response.body());
        JsonObject envelope = JsonParser.parseString(frames.getFirst()).getAsJsonObject();
        assertEquals("stream-err", envelope.get("id").getAsString());
        assertEquals(A2AErrorCodes.INVALID_PARAMS.code(), errorCode(envelope));
        assertFalse(envelope.has("result"));
    }

    @Test
    void streamingRejectsUnsupportedProtocolVersionWithSseErrorEvent() throws Exception {
        String body = """
                {"jsonrpc":"2.0","id":"stream-v","method":"SendStreamingMessage",
                 "params":{"message":{"role":"ROLE_USER","messageId":"m-1",
                 "parts":[{"kind":"text","text":"SF1234567890 到哪了？"}]}}}
                """;
        HttpResponse<String> response = post(A2A_PATH, body, "0.3");
        assertEquals(200, response.statusCode(), response.body());
        assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("text/event-stream"));
        List<String> frames = sseDataFrames(response.body());
        assertEquals(1, frames.size(), response.body());
        JsonObject envelope = JsonParser.parseString(frames.getFirst()).getAsJsonObject();
        assertEquals("stream-v", envelope.get("id").getAsString());
        assertEquals(A2AErrorCodes.VERSION_NOT_SUPPORTED.code(), errorCode(envelope));
        assertFalse(envelope.has("result"));
    }

    @Test
    void rawJsonRpcSendMessageEchoesIdAndCompletes() throws Exception {
        String body = """
                {"jsonrpc":"2.0","id":"raw-1","method":"SendMessage",
                 "params":{"message":{"role":"ROLE_USER","messageId":"m-1",
                 "parts":[{"kind":"text","text":"SF1234567890 到哪了？"}]}}}
                """;
        HttpResponse<String> response = post(A2A_PATH, body);
        assertEquals(200, response.statusCode());

        JsonObject envelope = JsonParser.parseString(response.body()).getAsJsonObject();
        assertEquals("raw-1", envelope.get("id").getAsString(), "响应体: " + response.body());
        assertEquals("2.0", envelope.get("jsonrpc").getAsString());
        JsonObject result = envelope.getAsJsonObject("result");
        assertTrue(result != null, "响应缺 result：" + response.body());
        JsonObject task = result.getAsJsonObject("task");
        assertTrue(task != null, "响应缺 task：" + response.body());
        JsonObject status = task.getAsJsonObject("status");
        assertTrue(status != null, "响应缺 status：" + response.body());
        assertEquals("TASK_STATE_COMPLETED", status.get("state").getAsString(), "响应体: " + response.body());
        String text = task.getAsJsonArray("artifacts").get(0).getAsJsonObject()
                .getAsJsonArray("parts").get(0).getAsJsonObject().get("text").getAsString();
        assertTrue(text.contains("已签收"), text);
    }

    @Test
    void rejectsUnknownMethodWithJsonRpcError() throws Exception {
        JsonObject envelope = postForError(
                "{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"GetTask\",\"params\":{\"id\":\"t\"}}", "1.0");
        assertEquals(7, envelope.get("id").getAsInt());
        assertEquals(A2AErrorCodes.METHOD_NOT_FOUND.code(), errorCode(envelope));
    }

    @Test
    void rejectsMalformedBody() throws Exception {
        JsonObject envelope = postForError("{not-json", "1.0");
        assertEquals(A2AErrorCodes.JSON_PARSE.code(), errorCode(envelope));
        assertTrue(envelope.get("id").isJsonNull(), "解析失败时 id 必须是 null");
        assertFalse(envelope.has("result"), "错误响应不能带 result");
    }

    @Test
    void rejectsNonObjectBodyWithInvalidRequest() throws Exception {
        HttpResponse<String> response = post(A2A_PATH, "[1,2]");
        assertEquals(200, response.statusCode());
        assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("application/json"));
        JsonObject envelope = JsonParser.parseString(response.body()).getAsJsonObject();
        assertEquals(A2AErrorCodes.INVALID_REQUEST.code(), errorCode(envelope));
        assertTrue(envelope.get("id").isJsonNull(), "无法确定 id 时必须是 null");
        assertFalse(envelope.has("result"));
    }

    @Test
    void rejectsMissingJsonrpcVersionWithInvalidRequest() throws Exception {
        JsonObject envelope = postForError(
                "{\"id\":\"i-1\",\"method\":\"SendMessage\",\"params\":{}}", "1.0");
        assertEquals(A2AErrorCodes.INVALID_REQUEST.code(), errorCode(envelope));
        assertEquals("i-1", envelope.get("id").getAsString(), "信封校验失败也要回显合法 id");
    }

    @Test
    void rejectsInvalidIdTypeWithInvalidRequest() throws Exception {
        JsonObject envelope = postForError(
                "{\"jsonrpc\":\"2.0\",\"id\":true,\"method\":\"SendMessage\",\"params\":{}}", "1.0");
        assertEquals(A2AErrorCodes.INVALID_REQUEST.code(), errorCode(envelope));
        assertTrue(envelope.get("id").isJsonNull(), "非法类型的 id 不能回显");
    }

    @Test
    void rejectsMissingMethodWithInvalidRequest() throws Exception {
        JsonObject envelope = postForError(
                "{\"jsonrpc\":\"2.0\",\"id\":9,\"params\":{}}", "1.0");
        assertEquals(A2AErrorCodes.INVALID_REQUEST.code(), errorCode(envelope));
        assertEquals(9, envelope.get("id").getAsInt());
    }

    @Test
    void rejectsMissingOrMalformedParamsWithInvalidParams() throws Exception {
        String[] bodies = {
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"SendMessage\"}",
                "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"SendMessage\",\"params\":\"bad\"}",
                "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"SendMessage\",\"params\":{}}"
        };
        for (int index = 0; index < bodies.length; index++) {
            JsonObject envelope = postForError(bodies[index], "1.0");
            assertEquals(A2AErrorCodes.INVALID_PARAMS.code(), errorCode(envelope), bodies[index]);
            assertEquals(index + 1, envelope.get("id").getAsInt(), bodies[index]);
        }
    }

    @Test
    void rejectsUnsupportedOrMissingProtocolVersion() throws Exception {
        String body = """
                {"jsonrpc":"2.0","id":"v-1","method":"SendMessage",
                 "params":{"message":{"role":"ROLE_USER","messageId":"m-1",
                 "parts":[{"kind":"text","text":"SF1234567890 到哪了？"}]}}}
                """;
        for (String version : new String[] {null, "0.3"}) {
            JsonObject envelope = postForError(body, version);
            assertEquals(A2AErrorCodes.VERSION_NOT_SUPPORTED.code(), errorCode(envelope),
                    "A2A-Version=" + version);
            assertEquals("v-1", envelope.get("id").getAsString());
            assertFalse(envelope.has("result"));
        }
    }

    /**
     * 真实 Nacos 契约闭环：注册卡片 → 独立客户端从 Nacos 读回 → 用读回的接口驱动官方 SDK 发消息。
     * 需要本机 Nacos 3.3.1 与已建的独立命名空间（默认 expressagent-it），默认测试不连网会跳过。
     */
    @Test
    void nacosStoredCardDrivesOfficialSdkClient() throws Exception {
        Assumptions.assumeTrue(Boolean.getBoolean("expressagent.nacos.it"),
                "设置 -Dexpressagent.nacos.it=true 后运行真实 Nacos 契约闭环");
        String serverAddr = System.getProperty("nacos.serverAddr", "127.0.0.1:8848");
        String namespace = System.getProperty("nacos.namespace", "expressagent-it");
        String username = System.getProperty("nacos.username", "nacos");
        String password = System.getProperty("nacos.password", "nacos");
        String agentName = "express-agent-it-" + Long.toHexString(System.nanoTime());
        String cardUrl = endpointUrl();
        AgentCard testCard = AgentCard.builder(ExpressAgentConfig.buildAgentCard(cardUrl))
                .name(agentName)
                .build();
        NacosRegistry registry = new NacosRegistry(
                new NacosRegistryProperties(serverAddr, "1000", namespace, username, password),
                List.of(testCard));
        AiService reader = null;
        try {
            registry.run(new DefaultApplicationArguments(new String[0]));
            reader = createNacosClient(serverAddr, namespace, username, password);
            AgentCardDetailInfo stored = reader.getAgentCard(agentName, "", "SERVICE");
            assertNotNull(stored);
            assertEquals(agentName, stored.getName());
            assertEquals(testCard.description(), stored.getDescription());
            assertEquals(testCard.version(), stored.getVersion());
            assertEquals("1.0", stored.getProtocolVersion());
            assertEquals("JSONRPC", stored.getSupportedInterfaces().getFirst().getProtocolBinding());
            assertEquals("1.0", stored.getSupportedInterfaces().getFirst().getProtocolVersion());
            assertEquals(cardUrl, stored.getSupportedInterfaces().getFirst().getUrl());
            assertEquals("query_express", stored.getSkills().getFirst().getId());

            // 只用 Nacos 读回的接口信息构造官方客户端
            AgentInterface storedInterface = new AgentInterface(
                    stored.getSupportedInterfaces().getFirst().getProtocolBinding(),
                    stored.getSupportedInterfaces().getFirst().getUrl(),
                    stored.getSupportedInterfaces().getFirst().getTenant(),
                    stored.getSupportedInterfaces().getFirst().getProtocolVersion());
            JSONRPCTransport transport = new JSONRPCTransport(new JdkA2AHttpClient(http), null, storedInterface, List.of());
            Message message = Message.builder().role(Message.Role.ROLE_USER).parts(new TextPart(QUERY)).build();
            MessageSendParams params = MessageSendParams.builder().message(message)
                    .configuration(MessageSendConfiguration.builder()
                            .acceptedOutputModes(List.of("text/plain")).returnImmediately(false).build())
                    .build();

            EventKind result = transport.sendMessage(params, null);

            Task task = assertInstanceOf(Task.class, result);
            assertEquals(TaskState.TASK_STATE_COMPLETED, task.status().state());
            String text = ((TextPart) task.artifacts().getFirst().parts().getFirst()).text();
            assertTrue(text.contains("顺丰速运"), text);
        } finally {
            if (reader != null) {
                try {
                    reader.shutdown();
                } catch (NacosException ignored) {
                    // 验证结束的清理不影响断言结果
                }
            }
            registry.shutdown();
        }
    }

    private AiService createNacosClient(String serverAddr, String namespace, String username, String password)
            throws NacosException {
        Properties properties = new Properties();
        properties.setProperty(PropertyKeyConst.SERVER_ADDR, serverAddr);
        properties.setProperty("nacos.server.grpc.port.offset", "1000");
        properties.setProperty(PropertyKeyConst.NAMESPACE, namespace);
        properties.setProperty(PropertyKeyConst.USERNAME, username);
        properties.setProperty(PropertyKeyConst.PASSWORD, password);
        return AiFactory.createAiService(properties);
    }

    private String endpointUrl() {
        return "http://127.0.0.1:" + port + A2A_PATH;
    }

    private String get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString()).body();
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        return post(path, body, "1.0");
    }

    private HttpResponse<String> post(String path, String body, String a2aVersion) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json");
        if (a2aVersion != null) {
            builder.header("A2A-Version", a2aVersion);
        }
        return http.send(builder.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    /** POST 一个预期被拒绝的报文，断言 HTTP 200 并返回解析后的 JSON-RPC 错误信封。 */
    private JsonObject postForError(String body, String a2aVersion) throws Exception {
        HttpResponse<String> response = post(A2A_PATH, body, a2aVersion);
        assertEquals(200, response.statusCode(), "响应体: " + response.body());
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    private int errorCode(JsonObject envelope) {
        return envelope.getAsJsonObject("error").get("code").getAsInt();
    }

    /** 从 SSE 响应体提取每个事件的 data 负载；官方 SseFormatter 每帧含 data: 与 id: 行。 */
    private static List<String> sseDataFrames(String body) {
        List<String> payloads = new ArrayList<>();
        for (String frame : body.split("\n\n")) {
            for (String line : frame.split("\n")) {
                if (line.startsWith("data:")) {
                    payloads.add(line.substring("data:".length()).trim());
                }
            }
        }
        return payloads;
    }

    /**
     * 假模型：首轮返回 queryTrajectory 工具调用，用框架的 ToolCallingManager 真正执行
     * ExpressTools 上的 @Tool 注解后作答，让测试覆盖真实的工具装配链路。
     */
    static final class ToolLoopChatModel implements ChatModel {

        private final ToolCallingManager toolManager = ToolCallingManager.builder().build();
        private final ExpressTools expressTools;

        ToolLoopChatModel(ExpressTools expressTools) {
            this.expressTools = expressTools;
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            // 真模型会把自己的工具定义放进请求选项；假模型同样构造带工具回调的选项
            var options = ToolCallingChatOptions.builder()
                    .toolCallbacks(ToolCallbacks.from(expressTools))
                    .build();
            Prompt promptWithTools = new Prompt(prompt.getInstructions(), options);
            AssistantMessage toolCall = AssistantMessage.builder()
                    .content("")
                    .toolCalls(List.of(new AssistantMessage.ToolCall("call-1", "function", "queryTrajectory",
                            "{\"trackingNo\":\"" + extractTrackingNo(prompt) + "\"}")))
                    .build();
            ChatResponse requested = new ChatResponse(List.of(new Generation(toolCall)));
            ToolExecutionResult executed = toolManager.executeToolCalls(promptWithTools, requested);
            String toolText = executed.conversationHistory().getLast() instanceof ToolResponseMessage reply
                    && !reply.getResponses().isEmpty()
                    ? reply.getResponses().getFirst().responseData()
                    : "";
            return new ChatResponse(List.of(new Generation(new AssistantMessage("已按轨迹库查询：" + toolText))));
        }

        private String extractTrackingNo(Prompt prompt) {
            String userText = prompt.getInstructions().stream()
                    .filter(UserMessage.class::isInstance)
                    .map(item -> ((UserMessage) item).getText())
                    .findFirst().orElse("");
            Matcher matcher = Pattern.compile("[A-Za-z0-9]{8,20}").matcher(userText);
            String candidate = matcher.find() ? matcher.group() : "UNKNOWN000";
            return TrajectoryService.normalize(candidate);
        }

        /**
         * 流式假模型：首轮返回工具调用（由框架的 ToolCallingAdvisor 真正执行 @Tool），
         * 第二轮把工具结果拆成两块文本增量，覆盖真实的流式工具循环。
         */
        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            boolean hasToolResult = prompt.getInstructions().stream()
                    .anyMatch(ToolResponseMessage.class::isInstance);
            if (!hasToolResult) {
                AssistantMessage toolCall = AssistantMessage.builder()
                        .content("")
                        .toolCalls(List.of(new AssistantMessage.ToolCall("call-1", "function", "queryTrajectory",
                                "{\"trackingNo\":\"" + extractTrackingNo(prompt) + "\"}")))
                        .build();
                return Flux.just(new ChatResponse(List.of(new Generation(toolCall))));
            }
            String toolText = prompt.getInstructions().stream()
                    .filter(ToolResponseMessage.class::isInstance)
                    .map(ToolResponseMessage.class::cast)
                    .reduce((first, second) -> second)
                    .filter(reply -> !reply.getResponses().isEmpty())
                    .map(reply -> reply.getResponses().getFirst().responseData())
                    .orElse("");
            return Flux.just(
                    reasoningChunk("先调用轨迹查询工具核对单号。"),
                    textChunk("已按轨迹库查询："),
                    textChunk(toolText));
        }

        private ChatResponse textChunk(String text) {
            return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
        }

        private ChatResponse reasoningChunk(String text) {
            return new ChatResponse(List.of(new Generation(
                    AssistantMessage.builder().reasoning(ReasoningPart.of(text)).build())));
        }
    }
}
