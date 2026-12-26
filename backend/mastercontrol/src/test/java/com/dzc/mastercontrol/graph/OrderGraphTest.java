package com.dzc.mastercontrol.graph;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.dzc.mastercontrol.agent.AgentA;
import com.dzc.mastercontrol.agent.AgentB;
import com.dzc.mastercontrol.agent.AgentC;
import com.dzc.mastercontrol.agent.AgentD;
import com.dzc.mastercontrol.agent.AgentE;
import com.dzc.mastercontrol.agent.AgentF;
import com.dzc.mastercontrol.agent.AgentG;
import com.dzc.mastercontrol.model.OrderDetails;
import org.junit.jupiter.api.Test;
import org.springframework.ai.agent.AgentLifecycleHook;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.RunException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderGraphTest {

    private static final String QUESTION = "星河商城 1024 号订单，买了什么、哪家店卖的、什么时候到？";
    private static final String ANSWER = "你在小熊文具店买了蓝色书包，预计明天下午送达。";
    private final List<String> events = new CopyOnWriteArrayList<>();
    private final Map<String, Object> inputs = new ConcurrentHashMap<>();
    private final CountDownLatch queriesStarted = new CountDownLatch(3);

    private final AgentLifecycleHook observer = new AgentLifecycleHook() {
        @Override
        public void onAgentStart(ExecutionContext context) {
            if (context.getParent() == null) {
                return;
            }
            String path = context.getPath();
            events.add("start " + path);
            inputs.put(path, context.getInputValue());
            if (path.startsWith("queries[")) {
                // 三个分支必须都进入后才能继续。串行实现一定超时，不依赖耗时的微小差异。
                queriesStarted.countDown();
                try {
                    if (!queriesStarted.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("三个查询没有并行进入");
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(ex);
                }
            }
        }

        @Override
        public void onAgentCompletion(Object output, ExecutionContext context) {
            if (context.getParent() != null) {
                events.add("end " + context.getPath());
            }
        }
    };

    private OrderGraph graph(AgentD shop) {
        return new OrderGraph(new AgentA(), new AgentB(), new AgentC(), shop, new AgentE(),
                new AgentF(), new AgentG(), observer);
    }

    @Test
    void runsQueriesConcurrentlyWithOnlyTheirOwnIdAndJoinsBeforeSummary() {
        var result = graph(new AgentD()).run(QUESTION);

        assertThat(result.answer()).isEqualTo(ANSWER);
        assertThat(events).startsWith("start A/", "end A/", "start B/", "end B/")
                .endsWith("start F/", "end F/", "start G/", "end G/").hasSize(14);
        assertThat(events.subList(4, 7)).containsExactlyInAnyOrder(
                "start queries[C]/C/", "start queries[D]/D/", "start queries[E]/E/");
        assertThat(events.subList(7, 10)).containsExactlyInAnyOrder(
                "end queries[C]/C/", "end queries[D]/D/", "end queries[E]/E/");
        assertThat(inputs).containsEntry("queries[C]/C/", "P42").containsEntry("queries[D]/D/", "S08")
                .containsEntry("queries[E]/E/", "T77")
                .containsEntry("F/", new OrderDetails("蓝色书包", "小熊文具店", "明天下午"));
    }

    @Test
    void resumesFromCompletedParallelNodeWithoutReplayingAnyQuery() {
        var graph = graph(new AgentD());
        var paused = graph.pause(QUESTION);

        assertThat(paused.status()).isEqualTo("PAUSED");
        assertThat(paused.answer()).isNull();
        assertThat(events).hasSize(10).doesNotContain("start F/", "start G/");
        assertThat(graph.resume("unknown")).isEmpty();
        var resumed = graph.resume(paused.runId()).orElseThrow();

        assertThat(resumed).isEqualTo(new OrderGraph.Result(paused.runId(), "COMPLETED", ANSWER));
        assertThat(inputs.get("F/")).isEqualTo(new OrderDetails("蓝色书包", "小熊文具店", "明天下午"));
        assertThat(graph.resume(paused.runId())).isEmpty();
        assertThat(events).hasSize(14).endsWith("start F/", "end F/", "start G/", "end G/");
    }

    @Test
    void onlyOneConcurrentRequestCanResumeTheSameRun() throws Exception {
        var graph = graph(new AgentD());
        String id = graph.pause(QUESTION).runId();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> graph.resume(id));
            var second = executor.submit(() -> graph.resume(id));
            assertThat(List.of(first.get().isPresent(), second.get().isPresent()))
                    .containsExactlyInAnyOrder(true, false);
        }
        assertThat(events).hasSize(14);
    }

    @Test
    void branchFailureStopsBeforeSummaryAndDoesNotBecomeAPause() {
        var graph = graph(new AgentD() {
            @Override
            protected String execute(String shopId, ExecutionContext context) {
                throw new IllegalStateException("模拟店铺查询失败");
            }
        });

        assertThatThrownBy(() -> graph.pause(QUESTION)).isInstanceOf(RunException.class)
                .hasRootCauseMessage("模拟店铺查询失败");
        assertThat(events).doesNotContain("start F/", "start G/");
    }
}
