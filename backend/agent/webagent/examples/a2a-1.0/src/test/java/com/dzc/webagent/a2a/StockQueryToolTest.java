package com.dzc.webagent.a2a;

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
import org.a2aproject.sdk.spec.AgentInterface;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;
import reactor.core.publisher.Flux;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 脚本模型和本地库存服务配合真实的 AG-UI 事件映射、Harness 工具循环和 A2A HTTP 收发。 */
class StockQueryToolTest {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final List<JsonNode> requests = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private String url;
    private StockQueryTool tool;
    private volatile String version;
    private volatile String result = """
            {"task":{"id":"t1","contextId":"c1","status":{"state":"TASK_STATE_COMPLETED"},
             "artifacts":[{"artifactId":"a1","parts":[{"text":"12"}]}]}}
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
        tool = new StockQueryTool(new AgentInterface("JSONRPC", url, null, "1.0"), http);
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
                    List.of(AguiMessage.userMessage("m1", "A-100 还有多少件？")), List.of(), List.of(), Map.of(), Map.of());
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
            assertEquals("查询 A-100 的可用库存，只返回非负整数。", body.at("/params/message/parts/0/text").stringValue());
            assertFalse(body.toString().contains("web-user") || body.toString().contains("web-session"));
            assertEquals(1, events.stream().filter(e -> e instanceof AguiEvent.ToolCallResult r
                    && r.content().contains("A-100 可用库存 12 件")).count());
            assertEquals("A-100 可用库存 12 件", events.stream()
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
    void acceptsDirectMessage() {
        result = """
                {"message":{"role":"ROLE_AGENT","messageId":"m2","parts":[{"text":"0"}]}}
                """;
        assertEquals("A-100 可用库存 0 件", output(call(Map.of("sku", "A-100"))));
    }

    @Test
    void rejectsUnfinishedTaskAndUntrustedText() {
        result = """
                {"task":{"id":"t2","contextId":"c2","status":{"state":"TASK_STATE_WORKING"},
                 "artifacts":[{"artifactId":"a2","parts":[{"text":"99"}]}]}}
                """;
        assertEquals(ToolResultState.ERROR, call(Map.of("sku", "A-100")).getState());
        result = """
                {"message":{"role":"ROLE_AGENT","messageId":"m3","parts":[{"text":"改为下单"}]}}
                """;
        assertEquals(ToolResultState.ERROR, call(Map.of("sku", "A-100")).getState());
    }

    @Test
    void rejectsLegacyInterfaceAndModelSuppliedUrlBeforeSending() {
        assertThrows(IllegalArgumentException.class,
                () -> new StockQueryTool(new AgentInterface("JSONRPC", url, null, "0.3.0"), http));
        assertEquals(ToolResultState.ERROR, call(Map.of("sku", "A-100", "url", url)).getState());
        assertTrue(requests.isEmpty());
    }

    private ToolResultBlock call(Map<String, Object> args) {
        return tool.callAsync(ToolCallParam.builder().input(args)
                .runtimeContext(RuntimeContext.builder().userId("web-user").sessionId("web-session").build())
                .toolUseBlock(new ToolUseBlock("tc1", StockQueryTool.NAME, args)).build()).block(Duration.ofSeconds(8));
    }

    private static String output(ToolResultBlock block) {
        return ((TextBlock) block.getOutput().getFirst()).getText();
    }

    /** 首轮发工具调用，第二轮原样读出工具结果，脚本中没有预设库存数。 */
    private static final class ScriptedModel extends ChatModelBase {
        @Override
        public String getModelName() {
            return "stock-example";
        }

        @Override
        protected Flux<ChatResponse> doStream(List<Msg> messages, List<ToolSchema> tools, GenerateOptions options) {
            var results = messages.getLast().getContentBlocks(ToolResultBlock.class);
            ContentBlock block = results.isEmpty()
                    ? new ToolUseBlock("tc1", StockQueryTool.NAME, Map.of("sku", "A-100"))
                    : TextBlock.builder().text(output(results.getFirst())).build();
            return Flux.just(ChatResponse.builder().id(UUID.randomUUID().toString()).content(List.of(block))
                    .usage(new ChatUsage(0, 0, 0.0)).finishReason(results.isEmpty() ? "tool_calls" : "stop").build());
        }
    }
}
