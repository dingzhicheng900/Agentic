package com.dzc.webagent.observability;

import io.opentelemetry.api.common.Attributes;

import java.util.Set;

/**
 * Span 属性白名单：只允许导出排障所需的安全元数据。
 *
 * <p>AgentScope 的 GenAI 属性、HTTP 属性和 webagent 关联字段在下面逐项登记；消息正文、思考内容、
 * 工具入参/结果、模型输入输出、URL 查询串和认证信息默认全部丢弃。异常事件与状态描述由
 * {@link SanitizingSpanProcessor} 另行清理。</p>
 */
public final class SpanAttributePolicy {

    private static final Set<String> ALLOWED = Set.of(
            "gen_ai.operation.name",
            "gen_ai.agent.name",
            "gen_ai.agent.id",
            "gen_ai.request.messages.count",
            "gen_ai.request.model",
            "gen_ai.request.tools.count",
            "gen_ai.tool.name",
            "gen_ai.tool.call.count",
            "gen_ai.tool.call.id",
            "gen_ai.usage.input_tokens",
            "gen_ai.usage.output_tokens",
            "gen_ai.usage.cache_creation.input_tokens",
            "gen_ai.usage.cache_read.input_tokens",
            "gen_ai.usage.reasoning.output_tokens",
            "agentscope.usage.tool_use_prompt_tokens",
            "agentscope.agent.reply_id",
            "http.request.method",
            "http.response.status_code",
            "http.route",
            "url.scheme",
            "url.path",
            "server.address",
            "server.port",
            "network.protocol.version",
            "webagent.trace_id",
            "webagent.session.id",
            "webagent.run.id",
            "webagent.user.id",
            "webagent.outcome"
    );

    SpanAttributePolicy() {
    }

    public static boolean allows(String key) {
        return key != null && ALLOWED.contains(key);
    }

    public static Attributes filter(Attributes attributes) {
        if (attributes == null || attributes.isEmpty()) {
            return Attributes.empty();
        }
        return attributes.toBuilder()
                .removeIf(key -> !allows(key.getKey()))
                .build();
    }
}
