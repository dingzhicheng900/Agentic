package com.dzc.webagent.a2a;

import com.alibaba.nacos.api.ai.model.a2a.AgentCapabilities;
import com.alibaba.nacos.api.ai.model.a2a.AgentCardDetailInfo;
import com.alibaba.nacos.api.ai.model.a2a.AgentInterface;
import com.alibaba.nacos.api.ai.model.a2a.AgentSkill;
import com.dzc.a2a.nacos.discovery.NacosAgentCatalog;
import com.sun.net.httpserver.HttpServer;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.agui.event.AguiEvent;
import io.agentscope.core.agui.model.AguiMessage;
import io.agentscope.core.agui.model.RunAgentInput;
import io.agentscope.core.agui.processor.AgentResolver;
import io.agentscope.core.agui.processor.AguiRequestProcessor;
import io.agentscope.core.agui.runtime.AguiRuntimeContextRequest;
import io.agentscope.core.message.ContentBlock;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.message.ToolResultState;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.model.ChatModelBase;
import io.agentscope.core.model.ChatResponse;
import io.agentscope.core.model.ChatUsage;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.ToolSchema;
import io.agentscope.core.tool.ToolCallParam;
import io.agentscope.harness.agent.HarnessAgent;
import org.a2aproject.sdk.spec.AgentCard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 脚本模型、本地 mock 远端与假目录配合真实的 AG-UI 事件映射、Harness 工具循环和 A2A HTTP 收发；
 * Nacos 过筛逻辑用纯函数直接构造 Nacos 模型验证，不连服务器。
 */
class A2aDelegateToolTest {

    private static final String AGENT = "快递小助";
    private static final String TASK = "查一下 SF1234567890 到哪了";

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final List<JsonNode> requests = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private String url;
    private A2aDelegateTool tool;
    private FakeCatalog catalog;
    private volatile String version;
    private volatile String result = """
            {"task":{"id":"t1","contextId":"c1","status":{"state":"TASK_STATE_COMPLETED"},
             "artifacts":[{"artifactId":"a1","parts":[{"text":"顺丰速运 SF1234567890，当前状态：已签收。"}]},
                          {"artifactId":"a2","parts":[{"text":"签收人：本人。"}]}]}}
            """;

    @BeforeEach
    void start() throws IOException {
        var json = JsonMapper.builder().build();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/a2a", exchange -> {
            try (exchange) {
                version = exchange.getRequestHeaders().getFirst("A2A-Version");
                JsonNode body = json.readTree(exchange.getRequestBody());
                requests.add(body);
                if ("SendStreamingMessage".equals(body.at("/method").asString(""))) {
                    byte[] reply = sseReply(body.get("id").toString()).getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                    exchange.sendResponseHeaders(200, reply.length);
                    exchange.getResponseBody().write(reply);
                    return;
                }
                byte[] reply = """
                        {"jsonrpc":"2.0","id":%s,"result":%s}
                        """.formatted(body.get("id"), result).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, reply.length);
                exchange.getResponseBody().write(reply);
            }
        });
        server.start();
        url = "http://127.0.0.1:" + server.getAddress().getPort() + "/a2a";
        catalog = new FakeCatalog(AGENT, nacosCard(List.of(rpcInterface(url, "1.0"))));
        tool = new A2aDelegateTool(catalog, http);
    }

    @AfterEach
    void stop() {
        server.stop(0);
        http.close();
    }

    @Test
    void aguiRoundTrip(@TempDir(cleanup = CleanupMode.NEVER) Path dir) {
        String previous = System.setProperty("agentscope.state.home", dir.resolve("state").toString());
        try (var agent = HarnessAgent.builder().name("web-agent").model(new ScriptedModel())
                .workspace(dir.resolve("workspace")).disableMemoryHooks().maxIters(3).build()) {
            agent.getToolkit().registerAgentTool(tool);
            var processor = AguiRequestProcessor.builder()
                    .agentResolver(new AgentResolver() {
                        @Override
                        public Agent resolveAgent(String agentId, String threadId) {
                            return agent;
                        }

                        @Override
                        public boolean hasMemory(RuntimeContext context) {
                            return true;
                        }
                    })
                    .runtimeContextResolver(r -> RuntimeContext.builder().userId((String) r.getNativeRequest()).build())
                    .build();
            var input = new RunAgentInput("web-session", "run-1",
                    List.of(AguiMessage.userMessage("m1", "SF1234567890 到哪了？")), List.of(), List.of(), Map.of(), Map.of());
            var request = AguiRuntimeContextRequest.<String>builder().input(input).nativeRequest("web-user")
                    .transport(AguiRuntimeContextRequest.Transport.CUSTOM).build();
            var events = processor.process(request).events().collectList().block(Duration.ofSeconds(15));

            assertEquals(1, requests.size());
            assertEquals("1.0", version);
            var body = requests.getFirst();
            assertEquals("2.0", body.at("/jsonrpc").stringValue());
            assertEquals("SendMessage", body.at("/method").stringValue());
            assertFalse(body.at("/params/message/messageId").asString("").isBlank());
            assertTrue(body.at("/params/message/contextId").isMissingNode());
            assertTrue(body.at("/params/message/taskId").isMissingNode());
            assertFalse(body.at("/params/configuration/returnImmediately").asBoolean());
            assertEquals("ROLE_USER", body.at("/params/message/role").stringValue());
            assertEquals(TASK, body.at("/params/message/parts/0/text").stringValue());
            // 登录用户与会话只留在 RuntimeContext，不进 A2A 报文
            assertFalse(body.toString().contains("web-user") || body.toString().contains("web-session"));
            assertEquals(1, events.stream().filter(e -> e instanceof AguiEvent.ToolCallResult r
                    && r.content().contains(AGENT + "：")).count());
            assertEquals("快递小助：顺丰速运 SF1234567890，当前状态：已签收。\n签收人：本人。",
                    events.stream()
                            .filter(AguiEvent.TextMessageContent.class::isInstance)
                            .map(e -> ((AguiEvent.TextMessageContent) e).delta()).collect(Collectors.joining()));
            assertEquals(1, events.stream().filter(AguiEvent.RunFinished.class::isInstance).count());
            assertFalse(events.stream().anyMatch(AguiEvent.RunError.class::isInstance));
        } finally {
            if (previous == null) System.clearProperty("agentscope.state.home");
            else System.setProperty("agentscope.state.home", previous);
        }
    }

    @Test
    void streamingCardStreamsProgressAndReturnsAnswer(@TempDir(cleanup = CleanupMode.NEVER) Path dir) {
        A2aDelegateTool streamingTool = new A2aDelegateTool(
                new FakeCatalog(AGENT, nacosCard(List.of(rpcInterface(url, "1.0")), true)), http);
        String previous = System.setProperty("agentscope.state.home", dir.resolve("state").toString());
        try (var agent = HarnessAgent.builder().name("web-agent").model(new ScriptedModel())
                .workspace(dir.resolve("workspace")).disableMemoryHooks().maxIters(3).build()) {
            agent.getToolkit().registerAgentTool(streamingTool);
            var processor = AguiRequestProcessor.builder()
                    .agentResolver(new AgentResolver() {
                        @Override
                        public Agent resolveAgent(String agentId, String threadId) {
                            return agent;
                        }

                        @Override
                        public boolean hasMemory(RuntimeContext context) {
                            return true;
                        }
                    })
                    .runtimeContextResolver(r -> RuntimeContext.builder().userId((String) r.getNativeRequest()).build())
                    .build();
            var input = new RunAgentInput("web-session", "run-1",
                    List.of(AguiMessage.userMessage("m1", "SF1234567890 到哪了？")), List.of(), List.of(), Map.of(), Map.of());
            var request = AguiRuntimeContextRequest.<String>builder().input(input).nativeRequest("web-user")
                    .transport(AguiRuntimeContextRequest.Transport.CUSTOM).build();
            var events = processor.process(request).events().collectList().block(Duration.ofSeconds(15));

            assertEquals(1, requests.size());
            assertEquals("SendStreamingMessage", requests.getFirst().at("/method").stringValue());
            List<AguiEvent.Custom> progress = events.stream()
                    .filter(AguiEvent.Custom.class::isInstance)
                    .map(AguiEvent.Custom.class::cast)
                    .filter(e -> A2aDelegateTool.PROGRESS_EVENT.equals(e.name()))
                    .toList();
            assertEquals(3, progress.size());
            Map<?, ?> reasoning = (Map<?, ?>) progress.get(0).value();
            assertEquals("tc1", reasoning.get("toolCallId"));
            assertEquals(AGENT, reasoning.get("agent"));
            assertEquals("reasoning", reasoning.get("channel"));
            assertEquals("先查单号。", reasoning.get("delta"));
            assertEquals("answer", ((Map<?, ?>) progress.get(1).value()).get("channel"));
            assertEquals("顺丰速运", ((Map<?, ?>) progress.get(1).value()).get("delta"));
            assertEquals("answer", ((Map<?, ?>) progress.get(2).value()).get("channel"));
            assertEquals("已签收。", ((Map<?, ?>) progress.get(2).value()).get("delta"));
            assertEquals(1, events.stream().filter(e -> e instanceof AguiEvent.ToolCallResult r
                    && (AGENT + "：顺丰速运已签收。").equals(r.content())).count());
            assertEquals("快递小助：顺丰速运已签收。",
                    events.stream()
                            .filter(AguiEvent.TextMessageContent.class::isInstance)
                            .map(e -> ((AguiEvent.TextMessageContent) e).delta()).collect(Collectors.joining()));
            assertFalse(events.stream().anyMatch(AguiEvent.RunError.class::isInstance));
        } finally {
            if (previous == null) System.clearProperty("agentscope.state.home");
            else System.setProperty("agentscope.state.home", previous);
        }
    }

    @Test
    void acceptsDirectAgentMessage() {
        result = """
                {"message":{"role":"ROLE_AGENT","messageId":"m2","parts":[{"text":"圆通速递 YTO9876543210 正在派送。"}]}}
                """;
        assertEquals(AGENT + "：圆通速递 YTO9876543210 正在派送。", output(call(Map.of("agent", AGENT, "task", TASK))));
    }

    @Test
    void rejectsUnfinishedTask() {
        result = """
                {"task":{"id":"t2","contextId":"c2","status":{"state":"TASK_STATE_WORKING"},
                 "artifacts":[{"artifactId":"a2","parts":[{"text":"派送中"}]}]}}
                """;
        assertEquals(ToolResultState.ERROR, call(Map.of("agent", AGENT, "task", TASK)).getState());
    }

    @Test
    void truncatesOverlongAnswer() {
        result = """
                {"message":{"role":"ROLE_AGENT","messageId":"m3","parts":[{"text":"%s"}]}}
                """.formatted("播".repeat(A2aDelegateTool.MAX_ANSWER_CHARS + 100));
        var block = call(Map.of("agent", AGENT, "task", TASK));
        // ToolResultBlock.text() 出厂是 RUNNING，终态由 harness 回填；这里只验证截断后的文本
        assertEquals(AGENT + "：" + "播".repeat(A2aDelegateTool.MAX_ANSWER_CHARS) + "…（已截断）", output(block));
    }

    @Test
    void rejectsUnknownAgentAndExtraParamsWithoutCallingRemote() {
        assertEquals(ToolResultState.ERROR, call(Map.of("agent", "不存在", "task", TASK)).getState());
        assertEquals(ToolResultState.ERROR,
                call(Map.of("agent", AGENT, "task", TASK, "url", url)).getState());
        assertTrue(requests.isEmpty());
        assertTrue(output(call(Map.of("agent", "不存在", "task", TASK))).contains(AGENT));
    }

    @Test
    void emptyRosterReportsControlledError() {
        catalog.snapshot = Map.of();
        assertEquals(ToolResultState.ERROR, call(Map.of("agent", AGENT, "task", TASK)).getState());
        assertTrue(output(call(Map.of("agent", AGENT, "task", TASK))).contains("远端名单为空"));
        assertTrue(requests.isEmpty());
    }

    @Test
    void rosterMiddlewareRendersSnapshotAndFailureFallback() {
        var middleware = new A2aRosterMiddleware(catalog);
        var rendered = middleware.onSystemPrompt(null, null, "人设").block(Duration.ofSeconds(2));
        assertTrue(rendered.contains("人设"));
        assertTrue(rendered.contains("<a2a_remote_agents>"));
        assertTrue(rendered.contains("- " + AGENT + "：查询快递轨迹的示例智能体"));
        catalog.fail = true;
        var fallback = new A2aRosterMiddleware(catalog).onSystemPrompt(null, null, "人设").block(Duration.ofSeconds(2));
        assertTrue(fallback.contains("不要调用 a2a_delegate"));
        catalog.fail = false;
        catalog.snapshot = Map.of();
        var empty = new A2aRosterMiddleware(catalog).onSystemPrompt(null, null, "人设").block(Duration.ofSeconds(2));
        assertTrue(empty.contains("当前没有可委派的远端智能体"));
    }

    @Test
    void filterDropsLegacyInterfacesAndForeignUrls() {
        var mapped = NacosAgentCatalog.filterSupportedCard(nacosCard(List.of(
                rpcInterface("http://127.0.0.1:18083/a2a", "0.3.0"),
                rpcInterface(url, "1.0"),
                rpcInterface("http://10.0.0.8:18083/a2a", "1.0"),
                rpcInterface("https://express.example.com/a2a", "1.0"),
                rpcInterface("http://127.0.0.1:18083/a2a#frag", "1.0"))));
        assertEquals(2, mapped.supportedInterfaces().size());
        assertEquals(url, mapped.supportedInterfaces().get(0).url());
        assertEquals("https://express.example.com/a2a", mapped.supportedInterfaces().get(1).url());
        assertNull(NacosAgentCatalog.filterSupportedCard(
                nacosCard(List.of(rpcInterface(url, "0.2.5")))));
        assertNull(NacosAgentCatalog.filterSupportedCard(null));
    }

    private ToolResultBlock call(Map<String, Object> args) {
        return tool.callAsync(ToolCallParam.builder().input(args)
                .runtimeContext(RuntimeContext.builder().userId("web-user").sessionId("web-session").build())
                .toolUseBlock(new ToolUseBlock("tc1", A2aDelegateTool.NAME, args)).build()).block(Duration.ofSeconds(8));
    }

    private static String output(ToolResultBlock block) {
        return ((TextBlock) block.getOutput().getFirst()).getText();
    }

    private static AgentInterface rpcInterface(String url, String protocolVersion) {
        var item = new AgentInterface();
        item.setProtocolBinding("JSONRPC");
        item.setUrl(url);
        item.setProtocolVersion(protocolVersion);
        return item;
    }

    /** Nacos 侧的 AgentCardDetailInfo 测试模型：只填目录过筛用得到的字段。 */
    private static AgentCardDetailInfo nacosCard(List<AgentInterface> interfaces) {
        return nacosCard(interfaces, false);
    }

    private static AgentCardDetailInfo nacosCard(List<AgentInterface> interfaces, boolean streaming) {
        var info = new AgentCardDetailInfo();
        info.setName(AGENT);
        info.setDescription("查询快递轨迹的示例智能体");
        info.setVersion("1.0.0");
        var capabilities = new AgentCapabilities();
        capabilities.setStreaming(streaming);
        info.setCapabilities(capabilities);
        var skill = new AgentSkill();
        skill.setId("query_express");
        skill.setName("查询快递轨迹");
        skill.setDescription("按快递单号播报承运方、当前状态与最近节点。");
        info.setSkills(new java.util.ArrayList<>(List.of(skill)));
        info.setSupportedInterfaces(interfaces);
        return info;
    }

    /** 流式响应的 SSE 帧：WORKING → reasoning → answer 两段 → COMPLETED。 */
    private static String sseReply(String id) {
        return frame(0, "{\"jsonrpc\":\"2.0\",\"id\":" + id
                + ",\"result\":{\"statusUpdate\":{\"taskId\":\"t-stream\",\"contextId\":\"c-stream\","
                + "\"status\":{\"state\":\"TASK_STATE_WORKING\",\"timestamp\":\"2026-12-23T06:00:00Z\"},\"metadata\":{}}}}")
                + artifactFrame(1, id, "r1", "reasoning", "先查单号。", false)
                + artifactFrame(2, id, "a1", "answer", "顺丰速运", false)
                + artifactFrame(3, id, "a1", "answer", "已签收。", true)
                + frame(4, "{\"jsonrpc\":\"2.0\",\"id\":" + id
                + ",\"result\":{\"statusUpdate\":{\"taskId\":\"t-stream\",\"contextId\":\"c-stream\","
                + "\"status\":{\"state\":\"TASK_STATE_COMPLETED\",\"timestamp\":\"2026-12-23T06:00:01Z\"},"
                + "\"metadata\":{}}}}");
    }

    private static String artifactFrame(int eventId, String id, String artifactId, String channel,
            String text, boolean append) {
        return frame(eventId, "{\"jsonrpc\":\"2.0\",\"id\":" + id
                + ",\"result\":{\"artifactUpdate\":{\"taskId\":\"t-stream\",\"contextId\":\"c-stream\","
                + "\"artifact\":{\"artifactId\":\"" + artifactId + "\",\"name\":\"\",\"description\":\"\","
                + "\"parts\":[{\"text\":\"" + text + "\",\"metadata\":{},\"filename\":\"\",\"mediaType\":\"\"}],"
                + "\"metadata\":{\"channel\":\"" + channel + "\"},\"extensions\":[]},"
                + "\"append\":" + append + ",\"lastChunk\":false,\"metadata\":{}}}}");
    }

    private static String frame(int eventId, String json) {
        return "data: " + json + "\nid: " + eventId + "\n\n";
    }

    /** 假目录：名单与故障态由测试直接控制，不连 Nacos。 */
    private static final class FakeCatalog implements A2aAgentCatalog {
        private volatile Map<String, AgentCard> snapshot;
        private volatile boolean fail;

        FakeCatalog(String name, AgentCardDetailInfo info) {
            snapshot = Map.of(name, NacosAgentCatalog.filterSupportedCard(info));
        }

        @Override
        public Map<String, AgentCard> snapshot() {
            if (fail) {
                throw new NacosAgentCatalog.A2aCatalogException("Nacos 未响应", null);
            }
            return snapshot;
        }
    }

    /** 首轮发 a2a_delegate 调用，第二轮原样读出工具结果，脚本中没有预设轨迹内容。 */
    private static final class ScriptedModel extends ChatModelBase {
        @Override
        public String getModelName() {
            return "a2a-delegate-example";
        }

        @Override
        protected Flux<ChatResponse> doStream(List<Msg> messages, List<ToolSchema> tools, GenerateOptions options) {
            var results = messages.getLast().getContentBlocks(ToolResultBlock.class);
            ContentBlock block = results.isEmpty()
                    ? new ToolUseBlock("tc1", A2aDelegateTool.NAME, Map.of("agent", AGENT, "task", TASK))
                    : TextBlock.builder().text(output(results.getFirst())).build();
            return Flux.just(ChatResponse.builder().id(UUID.randomUUID().toString()).content(List.of(block))
                    .usage(new ChatUsage(0, 0, 0.0)).finishReason(results.isEmpty() ? "tool_calls" : "stop").build());
        }

        private static String output(ToolResultBlock result) {
            return ((TextBlock) result.getOutput().getFirst()).getText();
        }
    }
}
