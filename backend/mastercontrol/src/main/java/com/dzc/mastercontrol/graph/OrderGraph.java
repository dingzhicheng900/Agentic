package com.dzc.mastercontrol.graph;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;

import com.dzc.mastercontrol.agent.AgentA;
import com.dzc.mastercontrol.agent.AgentB;
import com.dzc.mastercontrol.agent.AgentC;
import com.dzc.mastercontrol.agent.AgentD;
import com.dzc.mastercontrol.agent.AgentE;
import com.dzc.mastercontrol.agent.AgentF;
import com.dzc.mastercontrol.agent.AgentG;
import com.dzc.mastercontrol.model.OrderDetails;
import com.dzc.mastercontrol.model.OrderIds;
import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.AgentLifecycleHook;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.SelectionPolicy;
import org.springframework.ai.agent.checkpoint.CheckpointFeature;
import org.springframework.ai.agent.checkpoint.InMemoryCheckpointStore;
import org.springframework.ai.agent.graph.GraphAgent;
import org.springframework.ai.agent.graph.NodeInterceptor;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;
import org.springframework.stereotype.Service;

@Service
public class OrderGraph {

    private final GraphAgent<String, String> direct;
    private final GraphAgent<String, String> resumable;
    private final InMemoryCheckpointStore checkpoints = new InMemoryCheckpointStore();

    // REST 只暴露 runId。这里保留框架需要的完整标识，所有业务数据都由 CheckpointFeature 保存。
    private final ConcurrentMap<String, RunIdentification> paused = new ConcurrentHashMap<>();

    public OrderGraph(AgentA a, AgentB b, AgentC c, AgentD d, AgentE e, AgentF f, AgentG g,
            AgentLifecycleHook trace) {
        // all() 等齐三路。框架按声明顺序返回结果，即使 E 比 C 更早完成。
        Node<OrderIds, OrderDetails> queries = AgentNodes.parallel("queries",
                List.of(lookup(c, OrderIds::productId), lookup(d, OrderIds::shopId), lookup(e, OrderIds::trackingNo)),
                SelectionPolicy.<String>all(),
                values -> new OrderDetails(values.get(0), values.get(1), values.get(2)),
                OrderDetails.class);

        Graph<String, String> graph = Graph.sequence(AgentNodes.subAgent("A", a))
                .then(AgentNodes.subAgent("B", b))
                .then(queries)
                .then(AgentNodes.subAgent("F", f))
                .then(AgentNodes.subAgent("G", g))
                .build();

        // 同一张图。只有暂停演示需要保存快照、在 F 之前等待继续信号。
        direct = GraphAgent.builder(graph).hook(trace).build();
        resumable = GraphAgent.builder(graph).hook(trace)
                .enable(new CheckpointFeature(checkpoints))
                .interceptor(pauseBeforeSummary())
                .build();
    }

    private static Node<OrderIds, String> lookup(Agent<String, String> agent, Function<OrderIds, String> selectId) {
        String name = agent.getName();
        return AgentNodes.builder(name).inputType(OrderIds.class).outputType(String.class)
                .action((ids, context) -> agent.nestedResult(selectId.apply(ids), context, name).output())
                .build();
    }

    private static NodeInterceptor pauseBeforeSummary() {
        var gate = AgentNodes.interrupt("beforeF", Object.class, Boolean.class, ignored -> "等待汇总");
        return (next, node, input, context) -> {
            if ("F".equals(node.getName())) {
                // 首次进入抛出框架的暂停信号。恢复时 gate 消费 true，F 仍收到检查点还原的三份数据。
                gate.execute(input, context);
            }
            return next.proceed(node, input, context);
        };
    }

    public Result run(String question) {
        var id = RunIdentification.random();
        return new Result(id.runId(), "COMPLETED", direct.result(question, id).output());
    }

    public Result pause(String question) {
        var id = RunIdentification.random();
        try {
            resumable.result(question, id);
            throw new IllegalStateException("未在 F 之前暂停");
        } catch (InteractionRequiredException interruption) {
            paused.put(id.runId(), interruption.getRunId());
            return new Result(id.runId(), "PAUSED", null);
        } catch (RuntimeException failure) {
            // POC 不重试失败任务，避免保留无法恢复的快照。
            checkpoints.delete(id);
            throw failure;
        }
    }

    public Optional<Result> resume(String runId) {
        // 原子领取，两个并发恢复请求至多一个能进入 F。
        RunIdentification id = paused.remove(runId);
        if (id == null) {
            return Optional.empty();
        }
        try {
            String answer = resumable.resumeResult(id, true).output();
            return Optional.of(new Result(runId, "COMPLETED", answer));
        } catch (RuntimeException failure) {
            checkpoints.delete(id);
            throw failure;
        }
    }

    public record Result(String runId, String status, String answer) {
    }
}
