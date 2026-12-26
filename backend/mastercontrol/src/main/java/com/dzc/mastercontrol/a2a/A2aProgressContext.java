package com.dzc.mastercontrol.a2a;

import org.springframework.ai.agent.ExecutionContext;

/** 工具执行期间的当前运行上下文；由拦截器写入，供 A2aDelegateTool 捕获后跨线程发布进度事件。 */
public final class A2aProgressContext {

    private static final ThreadLocal<ExecutionContext> CURRENT = new ThreadLocal<>();

    private A2aProgressContext() {
    }

    public static void set(ExecutionContext context) {
        CURRENT.set(context);
    }

    public static void clear() {
        CURRENT.remove();
    }

    /** 在工具调用线程上取出当前上下文，供远端 SSE 回调线程安全发布事件。 */
    public static ExecutionContext current() {
        return CURRENT.get();
    }

    public static void publish(ExecutionContext context, String agent, String channel, String delta) {
        if (context == null) {
            return;
        }
        context.getPipeline().publish(new A2aProgressEvent(context.getPath(), agent, channel, delta));
    }
}
