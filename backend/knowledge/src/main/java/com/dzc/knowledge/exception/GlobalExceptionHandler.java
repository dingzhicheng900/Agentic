package com.dzc.knowledge.exception;

import java.util.NoSuchElementException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {
    @ExceptionHandler(NoSuchElementException.class)
    ProblemDetail missing() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "分店不存在或已删除");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail invalid(IllegalArgumentException ex) {
        log.warn("无法完成查询 type={}", ex.getClass().getSimpleName());
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "无法完整解析或执行条件，请核实输入并重试。");
    }

    @ExceptionHandler(RuntimeException.class)
    ProblemDetail failed(RuntimeException ex) {
        Throwable cause = org.springframework.core.NestedExceptionUtils.getMostSpecificCause(ex);
        log.error("查询失败 type={} cause={}", ex.getClass().getSimpleName(), cause.getClass().getSimpleName());
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "查询失败，请稍后重试。");
    }
}
