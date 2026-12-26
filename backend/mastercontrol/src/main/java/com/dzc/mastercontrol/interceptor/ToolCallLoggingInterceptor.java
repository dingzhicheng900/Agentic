package com.dzc.mastercontrol.interceptor;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.tools.ToolCallInterceptor;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class ToolCallLoggingInterceptor implements ToolCallInterceptor {

    @Override
    public String aroundToolCall(Joinpoint next, String name, String arguments, ExecutionContext context) {
        String result = next.proceed(name, arguments, context);
        log.info("runId={} {} input={} output={}", context.getRunId().runId(), name, arguments, result);
        return result;
    }
}
