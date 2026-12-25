package com.dzc.webagent.observability;

import com.dzc.webagent.a2ui.A2uiValidator;
import com.dzc.webagent.chat.ChatService;
import com.dzc.webagent.chat.SessionService;
import com.dzc.webagent.entity.ChatSession;
import io.agentscope.core.agui.event.AguiEvent;
import io.agentscope.core.agui.model.AguiMessage;
import io.agentscope.core.agui.model.RunAgentInput;
import io.agentscope.core.agui.processor.AguiRequestProcessor;
import io.agentscope.core.agui.runtime.AguiRuntimeContextRequest;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.harness.agent.HarnessAgent;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import reactor.core.publisher.Flux;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ChatServiceTracingTest {

    private final InMemorySpanExporter exporter = InMemorySpanExporter.create();
    private OpenTelemetryConfig config;

    @BeforeEach
    void setUp() {
        GlobalOpenTelemetry.resetForTest();
        config = new OpenTelemetryConfig();
        @SuppressWarnings("unchecked")
        ObjectProvider<SpanExporter> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(exporter);
        config.webAgentOpenTelemetry(true, "webagent", "", "", provider);
    }

    @AfterEach
    void tearDown() {
        config.closeOwnedSdk();
        GlobalOpenTelemetry.resetForTest();
    }

    @Test
    void chatSpanInheritsHttpParentAndRecordsSafeOutcome() {
        SessionService sessions = mock(SessionService.class);
        HarnessAgent agent = mock(HarnessAgent.class);
        AguiRequestProcessor processor = mock(AguiRequestProcessor.class);
        A2uiValidator validator = mock(A2uiValidator.class);
        ChatService service = new ChatService(sessions, agent, processor, validator,
                GlobalOpenTelemetry.get());

        RunAgentInput input = RunAgentInput.builder()
                .threadId("session-1")
                .runId("run-1")
                .messages(List.of(AguiMessage.userMessage("m1", "secret question")))
                .build();
        when(sessions.owned("user-1", "session-1")).thenReturn(new ChatSession());
        when(processor.extractLatestUserMessage(input)).thenReturn(input);
        when(processor.process(any(AguiRuntimeContextRequest.class))).thenReturn(
                new AguiRequestProcessor.ProcessResult(agent, Flux.just(
                        new AguiEvent.RunStarted("session-1", "run-1"),
                        new AguiEvent.RunFinished("session-1", "run-1")), RuntimeContext.empty()));

        Span parent = GlobalOpenTelemetry.getTracer("test").spanBuilder("http-parent").startSpan();
        service.run("user-1", input, new RequestTraceContext("app-trace", parent.getSpanContext()))
                .collectList().block();
        parent.end();

        assertThat(exporter.getFinishedSpanItems())
                .filteredOn(span -> span.getName().equals("webagent.chat.run"))
                .singleElement().satisfies(span -> {
                    assertThat(span.getParentSpanId()).isEqualTo(parent.getSpanContext().getSpanId());
                    assertThat(span.getAttributes().get(io.opentelemetry.api.common.AttributeKey
                            .stringKey("webagent.session.id"))).isEqualTo("session-1");
                    assertThat(span.getAttributes().get(io.opentelemetry.api.common.AttributeKey
                            .stringKey("webagent.outcome"))).isEqualTo("completed");
                    assertThat(span.toString()).doesNotContain("secret question");
                });
    }
}
