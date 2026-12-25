package com.dzc.webagent.observability;

import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.ModelCallEndEvent;
import io.agentscope.core.event.ToolResultEndEvent;
import io.agentscope.core.message.ToolResultState;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.middleware.ActingInput;
import io.agentscope.core.middleware.AgentInput;
import io.agentscope.core.middleware.ModelCallInput;
import io.agentscope.core.model.ChatUsage;
import io.agentscope.core.model.Model;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentMetricsMiddlewareTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final AgentMetricsMiddleware middleware = new AgentMetricsMiddleware(registry);

    @Test
    void recordsSuccessfulAgentRun() {
        middleware.onAgent(null, RuntimeContext.empty(), new AgentInput(List.of()), input -> Flux.empty())
                .blockLast();

        assertThat(registry.get("webagent.agent.runs").tag("outcome", "success").counter().count())
                .isEqualTo(1);
        assertThat(registry.get("webagent.agent.duration").tag("outcome", "success").timer().count())
                .isEqualTo(1);
    }

    @Test
    void recordsFailedAgentRun() {
        assertThatThrownBy(() -> middleware.onAgent(null, RuntimeContext.empty(), new AgentInput(List.of()),
                        input -> Flux.error(new IllegalStateException("boom")))
                .blockLast())
                .isInstanceOf(IllegalStateException.class);

        assertThat(registry.get("webagent.agent.runs").tag("outcome", "error").counter().count())
                .isEqualTo(1);
    }

    @Test
    void recordsCancelledAgentRun() {
        var disposable = middleware.onAgent(null, RuntimeContext.empty(), new AgentInput(List.of()),
                        input -> Flux.never())
                .subscribe();
        disposable.dispose();

        assertThat(registry.get("webagent.agent.runs").tag("outcome", "cancelled").counter().count())
                .isEqualTo(1);
    }

    @Test
    void recordsModelTokensWithoutMessageContent() {
        Model model = mock(Model.class);
        when(model.getModelName()).thenReturn("test-model");
        ModelCallInput input = new ModelCallInput(List.of(), List.of(), null, model);
        ChatUsage usage = new ChatUsage(10, 4, 2, 1, 3, 0, 0.5);

        middleware.onModelCall(null, RuntimeContext.empty(), input,
                        ignored -> Flux.just(new ModelCallEndEvent("reply-1", usage)))
                .blockLast();

        assertThat(registry.get("webagent.model.calls").tag("model", "test-model")
                .tag("outcome", "success").counter().count()).isEqualTo(1);
        assertThat(registry.get("webagent.model.tokens").tag("model", "test-model")
                .tag("token_type", "input").counter().count()).isEqualTo(10);
        assertThat(registry.get("webagent.model.tokens").tag("model", "test-model")
                .tag("token_type", "output").counter().count()).isEqualTo(4);
    }

    @Test
    void recordsToolResultStates() {
        ToolUseBlock call = new ToolUseBlock("call-1", "read_file", Map.of("path", "secret"));
        ActingInput input = new ActingInput(List.of(call));

        middleware.onActing(null, RuntimeContext.empty(), input, ignored -> Flux.just(
                        new ToolResultEndEvent("reply-1", "call-1", "read_file", ToolResultState.ERROR)))
                .blockLast();

        assertThat(registry.get("webagent.tool.calls").tag("tool", "read_file")
                .tag("outcome", "error").counter().count()).isEqualTo(1);
        assertThat(registry.get("webagent.tool.results").tag("tool", "read_file")
                .tag("state", "error").counter().count()).isEqualTo(1);
        assertThat(registry.getMeters().toString()).doesNotContain("secret");
    }
}
