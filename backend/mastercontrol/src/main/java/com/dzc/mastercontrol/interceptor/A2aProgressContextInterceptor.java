package com.dzc.mastercontrol.interceptor;

import com.dzc.mastercontrol.a2a.A2aProgressContext;
import org.jspecify.annotations.NonNull;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.tools.ToolCallInterceptor;
import org.springframework.stereotype.Component;

/** 在工具执行期间把当前 ExecutionContext 放入线程上下文，供委派工具发布进度事件。 */
@Component
public class A2aProgressContextInterceptor implements ToolCallInterceptor {

    @Override
    public @NonNull String aroundToolCall(@NonNull Joinpoint next, @NonNull String name, @NonNull String arguments,
                                          @NonNull ExecutionContext context) {
        A2aProgressContext.set(context);
        try {
            return next.proceed(name, arguments, context);
        } finally {
            A2aProgressContext.clear();
        }
    }
}
