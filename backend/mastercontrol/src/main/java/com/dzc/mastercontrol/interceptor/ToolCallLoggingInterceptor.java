package com.dzc.mastercontrol.interceptor;

import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.tools.ToolCallInterceptor;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class ToolCallLoggingInterceptor implements ToolCallInterceptor {

    @Override
    public @NonNull String aroundToolCall(@NonNull Joinpoint next, @NonNull String name, @NonNull String arguments,
                                          @NonNull ExecutionContext context) {
        String result = next.proceed(name, arguments, context);
        log.info("runId={} {} input={} output={}", context.getRunId().runId(), name, arguments, result);
        return result;
    }
}
