package com.dzc.webagent.a2ui;

import com.dzc.webagent.exception.BizException;
import com.dzc.webagent.exception.ErrorCode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Map;

/**
 * 用户在 A2UI 画面上的动作（forwardedProps 的 a2uiAction.userAction）→ 喂给 agent 的文本。
 * 动作键有两个来处：新传输是前端 thread.append 带的 runConfig（经 AG-UI 客户端落在 forwardedProps.runConfig），
 * 旧传输是顶层 a2uiAction（useAgUiSendA2uiAction，保留兼容）；顶层键优先。
 * forwardedProps 是客户端传来的，按不可信文本对待：只作为消息内容交给模型，不触发任何服务端动作；
 * 反序列化后超过 16 KB 按 400 处理。
 * 动作另落一条用户操作消息（messages.kind=user_action，见 SessionService.recordUserAction）：
 * 只为前端显示与刷新恢复，不进模型上下文——喂给 agent 的只有这里的注入文本；
 * summary() 是无伴随消息时该条记录的展示文本兜底。
 */
public final class A2uiActionInput {

    /** forwardedProps（或 forwardedProps.runConfig）里动作所在的键 */
    public static final String FORWARDED_PROP = "a2uiAction";

    /** forwardedProps 里 runConfig 透传所在的键（新传输） */
    public static final String RUN_CONFIG_PROP = "runConfig";

    private static final int MAX_BYTES = 16 * 1024;

    /** 摘要总长上限：展示文本超长截断（content 列无长度约束，纯展示考虑） */
    private static final int MAX_SUMMARY = 200;

    private A2uiActionInput() {
    }

    /** 提取结果：actionJson 供用户操作消息落库（a2ui 列），actionText 喂 agent，summary 是展示文本兜底 */
    public record Extracted(String actionJson, String actionText, String summary) {
    }

    /**
     * 从 RunAgentInput 的 forwardedProps 里取出动作（a2uiAction.userAction，兼容顶层与 runConfig 两个来处），
     * 转成给 agent 的文本并带出动作 JSON；没有动作或形状不对时返回 null（调用方按普通消息处理）。超长按 400 抛出。
     */
    public static Extracted extract(Map<String, Object> forwardedProps) {
        if (forwardedProps == null) {
            return null;
        }
        Object wrapper = forwardedProps.get(FORWARDED_PROP);
        if (!(wrapper instanceof Map<?, ?>) && forwardedProps.get(RUN_CONFIG_PROP) instanceof Map<?, ?> runConfig) {
            wrapper = runConfig.get(FORWARDED_PROP);
        }
        if (!(wrapper instanceof Map<?, ?> actionMap)) {
            return null;
        }
        Object userAction = actionMap.get("userAction");
        if (!(userAction instanceof Map<?, ?> action) || action.isEmpty()) {
            return null;
        }
        String json = toJson(userAction);
        if (json == null || json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            if (json != null) {
                throw new BizException(ErrorCode.ACTION_TOO_LARGE);
            }
            return null;
        }
        String text = """
                [A2UI 界面动作]
                用户刚在对话界面的卡片上做了操作（未在聊天框输入文字），请根据下面的动作内容继续对话。
                动作 JSON：%s""".formatted(json);
        return new Extracted(json, text, summary(action));
    }

    /**
     * 动作的展示文本（用户操作消息的 content 兜底）：动作自带 userMessage 时直接用；
     * 否则「已通过界面卡片提交（动作名）：k=v、k=v」。集合值用「、」连接，其余非原始值序列化成 JSON。
     */
    private static String summary(Map<?, ?> action) {
        if (action.get("userMessage") instanceof String userMessage && !userMessage.isBlank()) {
            return userMessage.trim();
        }
        String name = action.get("name") instanceof String n && !n.isBlank() ? n : "未命名动作";
        StringBuilder sb = new StringBuilder("已通过界面卡片提交（").append(name).append("）");
        if (action.get("context") instanceof Map<?, ?> context && !context.isEmpty()) {
            sb.append("：");
            boolean first = true;
            for (Map.Entry<?, ?> entry : context.entrySet()) {
                if (!first) {
                    sb.append("、");
                }
                first = false;
                sb.append(entry.getKey()).append("=").append(summaryValue(entry.getValue()));
            }
        }
        String text = sb.toString();
        return text.length() > MAX_SUMMARY ? text.substring(0, MAX_SUMMARY) + "…" : text;
    }

    /** 摘要里的单值：字符串原样、集合用「、」连接、其余（数字 / 布尔 / 嵌套结构）序列化成 JSON */
    private static String summaryValue(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof Collection<?> items) {
            return items.stream().map(A2uiActionInput::summaryValue)
                    .collect(java.util.stream.Collectors.joining("、"));
        }
        if (value instanceof String s) {
            return s;
        }
        if (value instanceof Number || value instanceof Boolean) {
            return String.valueOf(value);
        }
        String json = toJson(value);
        return json != null ? json : String.valueOf(value);
    }

    private static String toJson(Object value) {
        try {
            return JsonMapper.builder().build().writeValueAsString(value);
        } catch (RuntimeException e) {
            // 提取路径：序列化不动的动作无法表达给模型，按没有动作处理（由空输入判定走 400）；
            // 摘要路径：调用方自行回退 String.valueOf
            return null;
        }
    }
}
