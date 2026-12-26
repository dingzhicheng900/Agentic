package com.dzc.mastercontrol.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.agent.AgentRunResult;
import org.springframework.ai.agent.graph.ModelGraphAgent;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@Slf4j
@RestController
public class GraphController {

    private final ModelGraphAgent<String, String> orchestrator;

    public GraphController(ModelGraphAgent<String, String> orchestrator) {
        this.orchestrator = orchestrator;
    }

    @PostMapping("/api/graph/run")
    public Result run(@RequestBody Request request) {
        if (request.question() == null || request.question().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请提供问题");
        }
        AgentRunResult<String> result = orchestrator.result(request.question());
        String runId = result.runId().runId();
        String answer = result.output();
        log.info("runId={} question={} answer={}", runId, request.question(), answer);
        return new Result(runId, "COMPLETED", answer);
    }

    public record Request(String question) {
    }

    public record Result(String runId, String status, String answer) {
    }
}
