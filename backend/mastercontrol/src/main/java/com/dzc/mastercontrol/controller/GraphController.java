package com.dzc.mastercontrol.controller;

import com.dzc.mastercontrol.graph.OrderGraph;
import com.dzc.mastercontrol.graph.OrderGraph.Result;
import org.springframework.ai.agent.RunException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/graph")
public class GraphController {

    private static final String EXAMPLE = "星河商城 1024 号订单，买了什么、哪家店卖的、什么时候到？";

    private final OrderGraph graph;

    public GraphController(OrderGraph graph) {
        this.graph = graph;
    }

    @PostMapping("/run")
    public Result run(@RequestBody(required = false) Request request) {
        return graph.run(question(request));
    }

    @PostMapping("/pause")
    public Result pause(@RequestBody(required = false) Request request) {
        return graph.pause(question(request));
    }

    @PostMapping("/resume/{runId}")
    public Result resume(@PathVariable String runId) {
        return graph.resume(runId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到待恢复的任务"));
    }

    @ExceptionHandler(RunException.class)
    ProblemDetail handleFailure(RunException failure) {
        ProblemDetail problem = failure.getCause() instanceof IllegalArgumentException invalid
                ? ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, invalid.getMessage())
                : ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "订单查询失败");
        problem.setProperty("runId", failure.getRunId().runId());
        return problem;
    }

    private static String question(Request request) {
        if (request == null) {
            return EXAMPLE;
        }
        String value = request.question();
        if (value == null || value.isBlank() || value.length() > 500 || value.contains("\n") || value.contains("\r")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请提供 1 至 500 字的单行问题");
        }
        return value;
    }

    public record Request(String question) {
    }
}
