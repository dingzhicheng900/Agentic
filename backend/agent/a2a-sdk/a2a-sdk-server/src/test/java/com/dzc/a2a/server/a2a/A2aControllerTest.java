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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 控制器路由：按卡片名隔离卡片发现与消息调用，未知 Agent 返回 404。 */
class A2aControllerTest {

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
    void multiModeRoutesCardAndMessageByAgentId() throws Exception {
        A2aAgentRegistry registry = A2aAgentRegistry.multi(List.of(
                new A2aAgent(card("agent-a"), handler("a")),
                new A2aAgent(card("agent-b"), handler("b"))),
                properties(), executorService);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new A2aController(registry)).build();

        mockMvc.perform(get("/agents/agent-a/.well-known/agent-card.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("agent-a"));
        mockMvc.perform(get("/agents/agent-b/.well-known/agent-card.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("agent-b"));
        mockMvc.perform(get("/agents/missing/.well-known/agent-card.json"))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/agents/agent-a/a2a")
                        .header("A2A-Version", "1.0")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sendMessage("SF1")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("a-answer:SF1")));
        mockMvc.perform(post("/agents/agent-b/a2a")
                        .header("A2A-Version", "1.0")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sendMessage("SF2")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("b-answer:SF2")));
        mockMvc.perform(post("/agents/missing/a2a")
                        .header("A2A-Version", "1.0")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sendMessage("SF3")))
                .andExpect(status().isNotFound());
    }

    private static String sendMessage(String query) {
        return """
                {"jsonrpc":"2.0","id":"1","method":"SendMessage",
                 "params":{"message":{"role":"ROLE_USER","messageId":"m-1",
                 "parts":[{"kind":"text","text":"%s"}]}}}
                """.formatted(query);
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
