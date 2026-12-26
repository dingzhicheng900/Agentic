package com.dzc.mastercontrol.exception;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.agent.RunException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(RunException.class)
    ProblemDetail handleRunException(RunException failure) {
        log.error("runId={} 总控执行失败", failure.getRunId().runId(), failure);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_GATEWAY, "总控执行失败，请检查模型配置或工具调用。");
        problem.setProperty("runId", failure.getRunId().runId());
        return problem;
    }
}
