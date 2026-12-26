package com.dzc.mastercontrol.a2a;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.a2aproject.sdk.compat03.json.JsonUtil_v0_3;
import org.a2aproject.sdk.compat03.spec.AgentCapabilities_v0_3;
import org.a2aproject.sdk.compat03.spec.AgentCard_v0_3;
import org.a2aproject.sdk.compat03.spec.AgentSkill_v0_3;
import org.a2aproject.sdk.compat03.spec.Artifact_v0_3;
import org.a2aproject.sdk.compat03.spec.SendStreamingMessageResponse_v0_3;
import org.a2aproject.sdk.compat03.spec.TaskArtifactUpdateEvent_v0_3;
import org.a2aproject.sdk.compat03.spec.TaskState_v0_3;
import org.a2aproject.sdk.compat03.spec.TaskStatusUpdateEvent_v0_3;
import org.a2aproject.sdk.compat03.spec.TaskStatus_v0_3;
import org.a2aproject.sdk.compat03.spec.TextPart_v0_3;
import org.a2aproject.sdk.grpc.utils.JSONRPCUtils;
import org.a2aproject.sdk.grpc.utils.ProtoUtils;
import org.a2aproject.sdk.jsonrpc.common.json.JsonUtil;
import org.a2aproject.sdk.spec.AgentCapabilities;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.a2aproject.sdk.spec.AgentSkill;
import org.a2aproject.sdk.spec.Artifact;
import org.a2aproject.sdk.spec.TaskArtifactUpdateEvent;
import org.a2aproject.sdk.spec.TaskState;
import org.a2aproject.sdk.spec.TaskStatus;
import org.a2aproject.sdk.spec.TaskStatusUpdateEvent;
import org.a2aproject.sdk.spec.TextPart;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 用真实 RemoteAgentClient025 / 030 / 100 对接三套协议的本地假服务端，
 * 验证卡片发现、协议版本校验、流式进度透传与 Registry 的协议分配。
 */
class RemoteAgentClientProtocolTest {

    private final List<HttpServer> servers = new ArrayList<>();

    @AfterEach
    void stopServers() {
        servers.forEach(server -> server.stop(0));
    }

    @Test
    void realClientsRouteEachAgentToConfiguredProtocol() throws Exception {
        FakeServer order = startServer("025", "0.2.5", "思考-025", "订单结果", false);
        FakeServer express = startServer("030", "0.3.0", "思考-030", "物流结果", false);
        FakeServer meeting = startServer("100", "1.0", "思考-100", "会议室结果", false);
        RemoteAgentRegistry registry = new RemoteAgentRegistry(
                catalog(
                        discovered("order-agent", "0.2.5", order.baseUrl()),
                        discovered("express-agent", "0.3", express.baseUrl()),
                        discovered("meeting-room-agent", "1.0", meeting.baseUrl())),
                List.of(new RemoteAgentClient025(), new RemoteAgentClient030(), new RemoteAgentClient100()));

        assertAsk(registry, "order-agent", "1024", "思考-025", "订单结果");
        assertAsk(registry, "express-agent", "SF073921", "思考-030", "物流结果");
        assertAsk(registry, "meeting-room-agent", "10", "思考-100", "会议室结果");

        assertTrue(order.lastRequestBody().contains("1024"), order.lastRequestBody());
        assertTrue(express.lastRequestBody().contains("SF073921"), express.lastRequestBody());
        assertTrue(meeting.lastRequestBody().contains("10"), meeting.lastRequestBody());
    }

    @Test
    void rejectsCardWithMismatchedProtocolVersion() throws Exception {
        FakeServer wrong025 = startServer("025", "1.0", "r", "a", false);
        FakeServer wrong030 = startServer("030", "1.0", "r", "a", false);
        FakeServer wrong100 = startServer("100", "0.3.0", "r", "a", false);

        RemoteAgentException error025 = assertThrows(RemoteAgentException.class,
                () -> new RemoteAgentClient025().ask(wrong025.baseUrl(), "task", chunk -> { }));
        assertTrue(error025.getMessage().contains("协议版本不匹配"), error025.getMessage());
        RemoteAgentException error030 = assertThrows(RemoteAgentException.class,
                () -> new RemoteAgentClient030().ask(wrong030.baseUrl(), "task", chunk -> { }));
        assertTrue(error030.getMessage().contains("协议版本不匹配"), error030.getMessage());
        RemoteAgentException error100 = assertThrows(RemoteAgentException.class,
                () -> new RemoteAgentClient100().ask(wrong100.baseUrl(), "task", chunk -> { }));
        assertTrue(error100.getMessage().contains("协议版本不匹配"), error100.getMessage());
    }

    @Test
    void rejectsFailedRemoteTask() throws Exception {
        FakeServer failed025 = startServer("025", "0.2.5", "r", "a", true);
        FakeServer failed030 = startServer("030", "0.3.0", "r", "a", true);
        FakeServer failed100 = startServer("100", "1.0", "r", "a", true);

        RemoteAgentException error025 = assertThrows(RemoteAgentException.class,
                () -> new RemoteAgentClient025().ask(failed025.baseUrl(), "task", chunk -> { }));
        assertTrue(error025.getMessage().contains("任务失败"), error025.getMessage());
        RemoteAgentException error030 = assertThrows(RemoteAgentException.class,
                () -> new RemoteAgentClient030().ask(failed030.baseUrl(), "task", chunk -> { }));
        assertTrue(error030.getMessage().contains("任务失败"), error030.getMessage());
        RemoteAgentException error100 = assertThrows(RemoteAgentException.class,
                () -> new RemoteAgentClient100().ask(failed100.baseUrl(), "task", chunk -> { }));
        assertTrue(error100.getMessage().contains("任务失败"), error100.getMessage());
    }

    private static DiscoveredAgent discovered(String name, String protocol, String baseUrl) {
        return new DiscoveredAgent(name, name, "1.0.0",
                List.of(new DiscoveredInterface(protocol, baseUrl + "/a2a", baseUrl)),
                List.of());
    }

    private static RemoteAgentCatalog catalog(DiscoveredAgent... agents) {
        List<DiscoveredAgent> all = List.of(agents);
        return new RemoteAgentCatalog() {
            @Override
            public java.util.Optional<DiscoveredAgent> find(String name) {
                return all.stream().filter(agent -> agent.name().equals(name)).findFirst();
            }

            @Override
            public List<DiscoveredAgent> all() {
                return all;
            }

            @Override
            public String rosterDescription() {
                return all.stream().map(DiscoveredAgent::rosterLine)
                        .collect(java.util.stream.Collectors.joining("\n"));
            }
        };
    }

    private static void assertAsk(RemoteAgentRegistry registry, String agent, String task,
            String expectedReasoning, String expectedAnswer) {
        List<RemoteChunk> chunks = new ArrayList<>();
        String answer = registry.ask(agent, task, chunks::add);
        assertEquals(expectedAnswer, answer);
        assertEquals(2, chunks.size(), "应收到 reasoning 与 answer 各一块");
        assertEquals(RemoteChunk.REASONING, chunks.get(0).channel());
        assertEquals(expectedReasoning, chunks.get(0).delta());
        assertEquals(RemoteChunk.ANSWER, chunks.get(1).channel());
        assertEquals(expectedAnswer, chunks.get(1).delta());
    }

    private FakeServer startServer(String protocol, String cardProtocolVersion, String reasoning, String answer,
            boolean failed) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servers.add(server);
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        AtomicReference<String> lastRequest = new AtomicReference<>("");
        String cardPath = "025".equals(protocol) ? "/.well-known/agent.json" : "/.well-known/agent-card.json";
        server.createContext(cardPath, exchange -> {
            try {
                String cardJson = switch (protocol) {
                    case "025" -> card025(baseUrl, cardProtocolVersion);
                    case "030" -> card030(baseUrl, cardProtocolVersion);
                    default -> card100(baseUrl, cardProtocolVersion);
                };
                respond(exchange, "application/json", cardJson);
            } catch (Exception exception) {
                throw new IOException(exception);
            }
        });
        server.createContext("/a2a", exchange -> {
            try {
                lastRequest.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                String frames = switch (protocol) {
                    case "025" -> frames025(reasoning, answer, failed);
                    case "030" -> frames030(reasoning, answer, failed);
                    default -> frames100(reasoning, answer, failed);
                };
                respond(exchange, "text/event-stream", frames);
            } catch (Exception exception) {
                throw new IOException(exception);
            }
        });
        server.start();
        return new FakeServer(baseUrl, lastRequest);
    }

    private static void respond(HttpExchange exchange, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static String card025(String baseUrl, String protocolVersion) throws Exception {
        io.a2a.spec.AgentCard card = new io.a2a.spec.AgentCard.Builder()
                .name("fake-025")
                .description("fake 0.2.5")
                .url(baseUrl + "/a2a")
                .version("1.0.0")
                .capabilities(new io.a2a.spec.AgentCapabilities.Builder().streaming(true).build())
                .defaultInputModes(List.of("text/plain"))
                .defaultOutputModes(List.of("text/plain"))
                .skills(List.of(new io.a2a.spec.AgentSkill.Builder()
                        .id("s").name("s").description("s").tags(List.of("test")).build()))
                .preferredTransport("JSONRPC")
                .protocolVersion(protocolVersion)
                .build();
        return io.a2a.util.Utils.OBJECT_MAPPER.writeValueAsString(card);
    }

    private static String card030(String baseUrl, String protocolVersion) throws Exception {
        AgentCard_v0_3 card = new AgentCard_v0_3.Builder()
                .name("fake-030")
                .description("fake 0.3")
                .url(baseUrl + "/a2a")
                .version("1.0.0")
                .capabilities(new AgentCapabilities_v0_3.Builder().streaming(true).build())
                .defaultInputModes(List.of("text/plain"))
                .defaultOutputModes(List.of("text/plain"))
                .skills(List.of(new AgentSkill_v0_3.Builder().id("s").name("s").description("s").tags(List.of("test")).build()))
                .preferredTransport("JSONRPC")
                .protocolVersion(protocolVersion)
                .build();
        return JsonUtil_v0_3.toJson(card);
    }

    private static String card100(String baseUrl, String protocolVersion) throws Exception {
        AgentCard card = AgentCard.builder()
                .name("fake-100")
                .description("fake 1.0")
                .version("1.0.0")
                .capabilities(AgentCapabilities.builder().streaming(true).build())
                .defaultInputModes(List.of("text/plain"))
                .defaultOutputModes(List.of("text/plain"))
                .skills(List.of(AgentSkill.builder().id("s").name("s").description("s").tags(List.of("test")).build()))
                .supportedInterfaces(List.of(new AgentInterface("JSONRPC", baseUrl + "/a2a", null, protocolVersion)))
                .build();
        return JsonUtil.toJson(card);
    }

    private static String frames025(String reasoning, String answer, boolean failed) throws Exception {
        io.a2a.spec.TaskArtifactUpdateEvent reasoningEvent = artifact025("r1", "reasoning", reasoning);
        io.a2a.spec.TaskArtifactUpdateEvent answerEvent = artifact025("a1", "answer", answer);
        io.a2a.spec.TaskStatusUpdateEvent statusEvent = status025(failed);
        return frame(new io.a2a.spec.SendStreamingMessageResponse("id", reasoningEvent))
                + frame(new io.a2a.spec.SendStreamingMessageResponse("id", answerEvent))
                + frame(new io.a2a.spec.SendStreamingMessageResponse("id", statusEvent));
    }

    private static io.a2a.spec.TaskArtifactUpdateEvent artifact025(String artifactId, String channel, String text) {
        io.a2a.spec.Artifact artifact = new io.a2a.spec.Artifact.Builder()
                .artifactId(artifactId)
                .parts(List.of(new io.a2a.spec.TextPart(text)))
                .metadata(Map.of("channel", channel))
                .build();
        return new io.a2a.spec.TaskArtifactUpdateEvent.Builder()
                .taskId("t1")
                .contextId("c1")
                .artifact(artifact)
                .append(false)
                .lastChunk(true)
                .build();
    }

    private static io.a2a.spec.TaskStatusUpdateEvent status025(boolean failed) {
        io.a2a.spec.TaskState state = failed ? io.a2a.spec.TaskState.FAILED : io.a2a.spec.TaskState.COMPLETED;
        return new io.a2a.spec.TaskStatusUpdateEvent.Builder()
                .taskId("t1")
                .contextId("c1")
                .isFinal(true)
                .status(new io.a2a.spec.TaskStatus(state))
                .build();
    }

    private static String frames030(String reasoning, String answer, boolean failed) throws Exception {
        TaskArtifactUpdateEvent_v0_3 reasoningEvent = artifact030("r1", "reasoning", reasoning);
        TaskArtifactUpdateEvent_v0_3 answerEvent = artifact030("a1", "answer", answer);
        TaskStatusUpdateEvent_v0_3 statusEvent = status030(failed);
        return frame(JsonUtil_v0_3.toJson(new SendStreamingMessageResponse_v0_3("id", reasoningEvent)))
                + frame(JsonUtil_v0_3.toJson(new SendStreamingMessageResponse_v0_3("id", answerEvent)))
                + frame(JsonUtil_v0_3.toJson(new SendStreamingMessageResponse_v0_3("id", statusEvent)));
    }

    private static TaskArtifactUpdateEvent_v0_3 artifact030(String artifactId, String channel, String text) {
        Artifact_v0_3 artifact = new Artifact_v0_3.Builder()
                .artifactId(artifactId)
                .parts(List.of(new TextPart_v0_3(text)))
                .metadata(Map.of("channel", channel))
                .build();
        return new TaskArtifactUpdateEvent_v0_3("t1", artifact, "c1", false, true, null);
    }

    private static TaskStatusUpdateEvent_v0_3 status030(boolean failed) {
        TaskState_v0_3 state = failed ? TaskState_v0_3.FAILED : TaskState_v0_3.COMPLETED;
        return new TaskStatusUpdateEvent_v0_3("t1", new TaskStatus_v0_3(state), "c1", true, null);
    }

    private static String frames100(String reasoning, String answer, boolean failed) throws Exception {
        TaskArtifactUpdateEvent reasoningEvent = artifact100("r1", "reasoning", reasoning);
        TaskArtifactUpdateEvent answerEvent = artifact100("a1", "answer", answer);
        TaskStatusUpdateEvent statusEvent = status100(failed);
        return frame100(reasoningEvent) + frame100(answerEvent) + frame100(statusEvent);
    }

    private static TaskArtifactUpdateEvent artifact100(String artifactId, String channel, String text) {
        Artifact artifact = Artifact.builder()
                .artifactId(artifactId)
                .parts(List.of(new TextPart(text)))
                .metadata(Map.of("channel", channel))
                .build();
        return TaskArtifactUpdateEvent.builder()
                .taskId("t1")
                .contextId("c1")
                .artifact(artifact)
                .append(false)
                .lastChunk(true)
                .build();
    }

    private static TaskStatusUpdateEvent status100(boolean failed) {
        TaskState state = failed ? TaskState.TASK_STATE_FAILED : TaskState.TASK_STATE_COMPLETED;
        return TaskStatusUpdateEvent.builder()
                .taskId("t1")
                .contextId("c1")
                .status(new TaskStatus(state))
                .build();
    }

    private static String frame(Object response) throws Exception {
        return frame(io.a2a.util.Utils.OBJECT_MAPPER.writeValueAsString(response));
    }

    private static String frame100(org.a2aproject.sdk.spec.StreamingEventKind event) throws Exception {
        return "data: " + JSONRPCUtils.toJsonRPCResultResponse("id",
                ProtoUtils.ToProto.taskOrMessageStream(event)) + "\n\n";
    }

    private static String frame(String json) {
        return "data: " + json + "\n\n";
    }

    private record FakeServer(String baseUrl, AtomicReference<String> lastRequest) {
        String lastRequestBody() {
            return lastRequest.get();
        }
    }
}
