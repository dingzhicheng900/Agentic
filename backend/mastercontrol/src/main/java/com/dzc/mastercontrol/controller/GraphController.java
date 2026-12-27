package com.dzc.mastercontrol.controller;

import com.dzc.mastercontrol.a2a.A2aProgressEvent;
import com.dzc.mastercontrol.agent.DelegationGraph.Reply;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.agent.AgentEvent;
import org.springframework.ai.agent.AgentRun;
import org.springframework.ai.agent.AgentRunResult;
import org.springframework.ai.agent.RunEvent;
import org.springframework.ai.agent.RunException;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.graph.ModelGraphAgent;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;
import io.spring.streamsource.Source;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@RestController
public class GraphController {

    private static final MediaType SSE_MEDIA_TYPE = new MediaType("text", "event-stream", StandardCharsets.UTF_8);
    private static final JsonMapper JSON = JsonMapper.shared();
    private static final String RUN_FAILED_DETAIL = "总控执行失败，请检查模型配置或工具调用。";

    private final ModelGraphAgent<String, Reply> orchestrator;

    public GraphController(ModelGraphAgent<String, Reply> orchestrator) {
        this.orchestrator = orchestrator;
    }

    @PostMapping("/api/graph/run")
    public Result run(@RequestBody Request request) {
        if (request.question() == null || request.question().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请提供问题");
        }
        AgentRunResult<Reply> result = orchestrator.result(request.question());
        String runId = result.runId().runId();
        String answer = result.output().answer();
        log.info("runId={} question={} answer={}", runId, request.question(), answer);
        return new Result(runId, "COMPLETED", answer);
    }

    /** 流式透传远端 Agent 的 reasoning / answer 增量，最终发送 done 或 error 事件。 */
    @PostMapping(value = "/api/graph/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseBodyEmitter stream(@RequestBody Request request) {
        if (request.question() == null || request.question().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请提供问题");
        }
        ResponseBodyEmitter emitter = new ResponseBodyEmitter(0L);
        Thread.ofVirtual().name("mastercontrol-sse").start(() -> streamRun(request.question(), emitter));
        return emitter;
    }

    private void streamRun(String question, ResponseBodyEmitter emitter) {
        RunIdentification identification = RunIdentification.random();
        String runId = identification.runId();
        boolean terminalSent = false;
        try (AgentRun<Reply> run = orchestrator.run(question, identification, true)) {
            Source<AgentEvent> events = run.events();
            while (events.receiveNext()) {
                AgentEvent event = events.next();
                if (event instanceof A2aProgressEvent progress) {
                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("agent", progress.agent());
                    data.put("channel", progress.channel());
                    data.put("delta", progress.delta());
                    send(emitter, "a2a.progress", data);
                } else if (event instanceof RunEvent.RunCompletedEvent completed) {
                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("runId", runId);
                    data.put("status", "COMPLETED");
                    Reply reply = (Reply) completed.output();
                    data.put("answer", reply.streamRemainder());
                    send(emitter, "done", data);
                    terminalSent = true;
                } else if (event instanceof RunEvent.RunFailedEvent failed) {
                    log.error("runId={} 总控流式执行失败", failed.error().getRunId().runId(), failed.error());
                    sendError(emitter, runId, RUN_FAILED_DETAIL);
                    terminalSent = true;
                }
            }
            log.info("runId={} question={} 流式总控完成", runId, question);
        } catch (RunException failure) {
            log.error("runId={} 总控流式执行失败", failure.getRunId().runId(), failure);
            if (!terminalSent) {
                sendErrorQuietly(emitter, runId, RUN_FAILED_DETAIL);
            }
        } catch (IOException exception) {
            log.debug("runId={} SSE 客户端已断开", runId, exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            log.warn("runId={} 流式总控被中断", runId);
            if (!terminalSent) {
                sendErrorQuietly(emitter, runId, "总控执行被中断。");
            }
        } catch (RuntimeException exception) {
            log.error("runId={} 总控流式执行异常", runId, exception);
            if (!terminalSent) {
                sendErrorQuietly(emitter, runId, RUN_FAILED_DETAIL);
            }
        } finally {
            emitter.complete();
        }
    }

    private static void send(ResponseBodyEmitter emitter, String event, Map<String, Object> data) throws IOException {
        emitter.send("event: " + event + "\ndata: " + JSON.writeValueAsString(data) + "\n\n", SSE_MEDIA_TYPE);
    }

    private static void sendError(ResponseBodyEmitter emitter, String runId, String detail) throws IOException {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("runId", runId);
        data.put("status", "FAILED");
        data.put("detail", detail);
        send(emitter, "error", data);
    }

    private static void sendErrorQuietly(ResponseBodyEmitter emitter, String runId, String detail) {
        try {
            sendError(emitter, runId, detail);
        } catch (IOException | RuntimeException exception) {
            log.debug("runId={} 流式错误事件未能送达", runId, exception);
        }
    }

    public record Request(String question) {
    }

    public record Result(String runId, String status, String answer) {
    }
}
