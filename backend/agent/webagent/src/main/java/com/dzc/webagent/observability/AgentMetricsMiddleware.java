package com.dzc.webagent.observability;

import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.ModelCallEndEvent;
import io.agentscope.core.event.ToolResultEndEvent;
import io.agentscope.core.middleware.ActingInput;
import io.agentscope.core.middleware.AgentInput;
import io.agentscope.core.middleware.MiddlewareBase;
import io.agentscope.core.middleware.ModelCallInput;
import io.agentscope.core.message.ToolResultState;
import io.agentscope.core.message.ToolUseBlock;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.SignalType;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * AgentScope 生命周期指标。标签只使用有限集合，user/session/run id 不作为 metric tag。
 */
@Component
public class AgentMetricsMiddleware implements MiddlewareBase {

    private static final Set<String> KNOWN_TOOLS = Set.of(
            "ask_user", "render_a2ui", "read_file", "write_file", "edit_file",
            "execute", "bash", "spawn_agent", "researcher");

    private final MeterRegistry registry;

    public AgentMetricsMiddleware(MeterRegistry registry) {
        this.registry = registry;
    }

    @Override
    public Flux<AgentEvent> onAgent(Agent agent, RuntimeContext ctx, AgentInput input,
                                    Function<AgentInput, Flux<AgentEvent>> next) {
        return track("agent", 1, () -> next.apply(input));
    }

    @Override
    public Flux<AgentEvent> onModelCall(Agent agent, RuntimeContext ctx, ModelCallInput input,
                                        Function<ModelCallInput, Flux<AgentEvent>> next) {
        String model = modelTag(input.model() == null ? null : input.model().getModelName());
        return Flux.defer(() -> {
            Timer.Sample sample = Timer.start(registry);
            AtomicReference<String> failure = new AtomicReference<>();
            return Flux.defer(() -> next.apply(input))
                    .doOnNext(event -> {
                        if (event instanceof ModelCallEndEvent end && end.getUsage() != null) {
                            var usage = end.getUsage();
                            token(model, "input", usage.getInputTokens());
                            token(model, "output", usage.getOutputTokens());
                            token(model, "cache_read", usage.getCachedTokens());
                            token(model, "cache_creation", usage.getCacheCreationTokens());
                            token(model, "reasoning", usage.getReasoningTokens());
                            token(model, "tool_prompt", usage.getToolUsePromptTokens());
                        }
                    })
                    .doOnError(error -> failure.set("error"))
                    .doFinally(signal -> {
                        String outcome = signal == SignalType.CANCEL ? "cancelled" : failure.get();
                        if (outcome == null) {
                            outcome = "success";
                        }
                        sample.stop(timer("webagent.model.duration", "model", model, "outcome", outcome));
                        counter("webagent.model.calls", "model", model, "outcome", outcome).increment();
                    });
        });
    }

    @Override
    public Flux<AgentEvent> onActing(Agent agent, RuntimeContext ctx, ActingInput input,
                                     Function<ActingInput, Flux<AgentEvent>> next) {
        int callCount = input.toolCalls() == null ? 0 : input.toolCalls().size();
        String tool = toolTag(input.toolCalls());
        return Flux.defer(() -> {
            Timer.Sample sample = Timer.start(registry);
            AtomicReference<ToolResultState> aggregate = new AtomicReference<>(ToolResultState.SUCCESS);
            return Flux.defer(() -> next.apply(input))
                    .doOnNext(event -> {
                        if (event instanceof ToolResultEndEvent end) {
                            aggregate.updateAndGet(current -> merge(current, end.getState()));
                            counter("webagent.tool.results",
                                    "tool", safeToolTag(end.getToolCallName()),
                                    "state", stateTag(end.getState())).increment();
                        }
                    })
                    .doOnError(error -> aggregate.set(ToolResultState.ERROR))
                    .doFinally(signal -> {
                        ToolResultState state = signal == SignalType.CANCEL
                                ? ToolResultState.INTERRUPTED : aggregate.get();
                        String outcome = stateTag(state);
                        sample.stop(timer("webagent.tool.duration", "tool", tool, "outcome", outcome));
                        counter("webagent.tool.calls", "tool", tool, "outcome", outcome).increment(callCount);
                    });
        });
    }

    private Flux<AgentEvent> track(String operation, int count,
                                   java.util.function.Supplier<Flux<AgentEvent>> source) {
        return Flux.defer(() -> {
            Timer.Sample sample = Timer.start(registry);
            AtomicReference<String> failure = new AtomicReference<>();
            return Flux.defer(source)
                    .doOnError(error -> failure.set("error"))
                    .doFinally(signal -> {
                        String outcome = signal == SignalType.CANCEL ? "cancelled" : failure.get();
                        if (outcome == null) {
                            outcome = "success";
                        }
                        sample.stop(timer("webagent." + operation + ".duration", "outcome", outcome));
                        counter("webagent." + operation + ".runs", "outcome", outcome).increment(count);
                    });
        });
    }

    private void token(String model, String type, long amount) {
        if (amount > 0) {
            counter("webagent.model.tokens", "model", model, "token_type", type).increment(amount);
        }
    }

    private Counter counter(String name, String... tags) {
        return registry.counter(name, tags);
    }

    private Timer timer(String name, String... tags) {
        return registry.timer(name, tags);
    }

    private static ToolResultState merge(ToolResultState current, ToolResultState incoming) {
        if (incoming == null) {
            return current;
        }
        return switch (incoming) {
            case ERROR -> ToolResultState.ERROR;
            case DENIED -> current == ToolResultState.ERROR ? current : ToolResultState.DENIED;
            case INTERRUPTED -> current == ToolResultState.ERROR || current == ToolResultState.DENIED
                    ? current : ToolResultState.INTERRUPTED;
            case RUNNING, SUCCESS -> current;
        };
    }

    private static String stateTag(ToolResultState state) {
        return (state == null ? ToolResultState.SUCCESS : state).name().toLowerCase(Locale.ROOT);
    }

    private static String modelTag(String model) {
        return model == null || model.isBlank() ? "unknown" : model;
    }

    private static String toolTag(List<ToolUseBlock> calls) {
        if (calls == null || calls.isEmpty()) {
            return "unknown";
        }
        String first = calls.get(0).getName();
        boolean same = calls.stream().allMatch(call -> call.getName().equals(first));
        return same ? safeToolTag(first) : "batch";
    }

    private static String safeToolTag(String name) {
        return name != null && KNOWN_TOOLS.contains(name) ? name : "other";
    }
}
