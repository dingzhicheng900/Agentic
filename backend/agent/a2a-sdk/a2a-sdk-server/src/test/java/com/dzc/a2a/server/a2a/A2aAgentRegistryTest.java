package com.dzc.a2a.server.a2a;

import com.dzc.a2a.core.AgentChunk;
import com.dzc.a2a.core.AgentStreamHandler;
import com.dzc.a2a.server.config.A2aServerProperties;
import org.a2aproject.sdk.spec.AgentCapabilities;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 注册表模式选择与路由解析：单卡片走根路径，多卡片按卡片名解析且校验唯一性。 */
class A2aAgentRegistryTest {

    private ExecutorService executorService;

    @BeforeEach
    void setUp() {
        executorService = Executors.newVirtualThreadPerTaskExecutor();
    }

    @AfterEach
    void tearDown() {
        executorService.close();
    }

    @Test
    void multiModeResolvesEachAgentByCardName() {
        A2aAgentRegistry registry = A2aAgentRegistry.multi(List.of(
                new A2aAgent(card("agent-a"), handler("a")),
                new A2aAgent(card("agent-b"), handler("b"))),
                properties(), executorService);

        assertEquals("agent-a", registry.resolve("agent-a").orElseThrow().card().name());
        assertEquals("agent-b", registry.resolve("agent-b").orElseThrow().card().name());
        assertTrue(registry.resolve("missing").isEmpty());
    }

    @Test
    void multiModeRejectsDuplicateCardName() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> A2aAgentRegistry.multi(List.of(
                        new A2aAgent(card("agent-a"), handler("a")),
                        new A2aAgent(card("agent-a"), handler("b"))),
                        properties(), executorService));
        assertTrue(exception.getMessage().contains("agent-a"), exception.getMessage());
    }

    @Test
    void multiModeRejectsCardNameNotUsableAsPathSegment() {
        assertThrows(IllegalArgumentException.class,
                () -> A2aAgentRegistry.multi(List.of(
                        new A2aAgent(card("bad name"), handler("a"))),
                        properties(), executorService));
        assertThrows(IllegalArgumentException.class,
                () -> A2aAgentRegistry.multi(List.of(
                        new A2aAgent(card("bad/name"), handler("a"))),
                        properties(), executorService));
    }

    private static A2aServerProperties properties() {
        return new A2aServerProperties(false, 120, 120);
    }

    private static AgentCard card(String name) {
        return AgentCard.builder()
                .name(name)
                .description("测试卡片")
                .version("1.0.0")
                .capabilities(AgentCapabilities.builder().streaming(true).build())
                .defaultInputModes(List.of("text/plain"))
                .defaultOutputModes(List.of("text/plain"))
                .skills(List.of())
                .supportedInterfaces(List.of(
                        new AgentInterface("JSONRPC", "http://127.0.0.1:18090/agents/" + name + "/a2a", null, "1.0")))
                .build();
    }

    private static AgentStreamHandler handler(String name) {
        return new AgentStreamHandler() {
            @Override
            public String answer(String userInput) {
                return name + "-answer:" + userInput;
            }

            @Override
            public void stream(String userInput, Consumer<AgentChunk> consumer) {
                consumer.accept(new AgentChunk(AgentChunk.ANSWER, answer(userInput), true));
            }
        };
    }
}
