package com.dzc.webagent.observability;

import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.middleware.ActingInput;
import io.agentscope.core.middleware.AgentInput;
import io.agentscope.core.middleware.ModelCallInput;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.model.Model;
import io.agentscope.core.tracing.OtelTracingMiddleware;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.data.SpanData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentTracingMiddlewareTest {

    private final InMemorySpanExporter exporter = InMemorySpanExporter.create();
    private OpenTelemetryConfig config;

    @BeforeEach
    void setUp() {
        GlobalOpenTelemetry.resetForTest();
        config = new OpenTelemetryConfig();
        ObjectProvider<io.opentelemetry.sdk.trace.export.SpanExporter> provider =
                mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(exporter);
        config.webAgentOpenTelemetry(true, "webagent", "", "", provider);
    }

    @AfterEach
    void tearDown() {
        config.closeOwnedSdk();
        GlobalOpenTelemetry.resetForTest();
    }

    @Test
    void createsNestedAgentModelAndToolSpans() {
        Agent agent = mock(Agent.class);
        when(agent.getName()).thenReturn("test-agent");
        when(agent.getAgentId()).thenReturn("agent-1");
        Model model = mock(Model.class);
        when(model.getModelName()).thenReturn("test-model");
        RuntimeContext context = RuntimeContext.empty();
        OtelTracingMiddleware middleware = new OtelTracingMiddleware();

        AgentInput agentInput = new AgentInput(List.of());
        ModelCallInput modelInput = new ModelCallInput(List.of(), List.of(), null, model);
        ActingInput actingInput = new ActingInput(List.of(
                new ToolUseBlock("call-1", "read_file", Map.of("path", "secret-path"))));

        middleware.onAgent(agent, context, agentInput, ignored -> Flux.concat(
                        middleware.onModelCall(agent, context, modelInput, input -> Flux.empty()),
                        middleware.onActing(agent, context, actingInput, input -> Flux.empty())))
                .blockLast();

        List<SpanData> spans = exporter.getFinishedSpanItems();
        assertThat(spans).extracting(SpanData::getName)
                .containsExactlyInAnyOrder("invoke_agent test-agent", "chat test-model", "execute_tool read_file");
        SpanData agentSpan = spans.stream().filter(s -> s.getName().startsWith("invoke_agent"))
                .findFirst().orElseThrow();
        assertThat(spans).filteredOn(s -> !s.getName().startsWith("invoke_agent"))
                .allSatisfy(child -> assertThat(child.getParentSpanId()).isEqualTo(agentSpan.getSpanId()));
        assertThat(spans.toString()).doesNotContain("secret-path");
    }
}
