package com.dzc.webagent.a2ui;

import com.dzc.webagent.exception.BizException;
import com.dzc.webagent.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A2UI 动作回传的前后端契约（协议文档 A2UI_ACTION_PROTOCOL.md 的机器可验证面）：
 * 前端 action-send 以 runConfig: { custom: { a2uiAction: { userAction } } } 发送，
 * 经 AG-UI 客户端落到 forwardedProps.runConfig.a2uiAction；extract 是后端唯一入口，
 * 这里按前端发送的原样形状断言，两端字段名改动会在这里先红。
 * 摘要格式与前端 summarizeA2uiAction 保持一致（格式以前端为准）。
 */
class A2uiActionInputTest {

    /** 与 action-send.test.ts 里同一个动作：两端摘要一致是显式契约。用 LinkedHashMap 保键序对齐前端字面量 */
    private static final Map<String, Object> ACTION = action();

    private static Map<String, Object> action() {
        Map<String, Object> action = new LinkedHashMap<>();
        action.put("name", "submit_cloze");
        action.put("surfaceId", "a2ui-s1");
        action.put("sourceComponentId", "submit");
        action.put("timestamp", "2026-12-14T06:16:57.909Z");
        // 显式按前端对象字面量的顺序重建 context（Map.of 不保序，生产路径是 Jackson 解析的保序 Map）
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("a1", List.of("C"));
        context.put("a2", List.of("B", "A"));
        action.put("context", context);
        return action;
    }

    /** 新传输：forwardedProps.runConfig.a2uiAction（AG-UI 客户端解开 runConfig.custom 后的形状） */
    private static Map<String, Object> forwardedWith(Map<String, Object> actionWrapper) {
        Map<String, Object> props = new HashMap<>();
        props.put("runConfig", Map.of(A2uiActionInput.FORWARDED_PROP, actionWrapper));
        return props;
    }

    @Test
    void extractsFromRunConfigTransport() {
        A2uiActionInput.Extracted extracted = A2uiActionInput.extract(forwardedWith(Map.of("userAction", ACTION)));
        assertThat(extracted).isNotNull();
        // 喂给模型：注入文本带动作 JSON；动作 JSON 原样落库
        assertThat(extracted.actionText()).contains("A2UI 界面动作").contains("submit_cloze");
        assertThat(extracted.actionJson()).contains("\"surfaceId\":\"a2ui-s1\"");
        // 摘要与前端 summarizeA2uiAction 同格式（action-send.test.ts 同一字面量）
        assertThat(extracted.summary()).isEqualTo("已通过界面卡片提交（submit_cloze）：a1=C、a2=B、A");
    }

    /** 旧传输：forwardedProps 顶层 a2uiAction；顶层与 runConfig 同时存在时顶层优先 */
    @Test
    void legacyTopLevelKeyWinsOverRunConfig() {
        Map<String, Object> props = new HashMap<>(forwardedWith(Map.of("userAction", ACTION)));
        props.put(A2uiActionInput.FORWARDED_PROP,
                Map.of("userAction", Map.of("name", "legacy_action", "context", Map.of())));
        A2uiActionInput.Extracted extracted = A2uiActionInput.extract(props);
        assertThat(extracted).isNotNull();
        assertThat(extracted.summary()).contains("legacy_action");
    }

    /** 动作自带 userMessage 时摘要直接使用（与前端一致，去首尾空白） */
    @Test
    void userMessageBecomesSummary() {
        Map<String, Object> action = new HashMap<>(ACTION);
        action.put("userMessage", "  我选好了  ");
        A2uiActionInput.Extracted extracted =
                A2uiActionInput.extract(forwardedWith(Map.of("userAction", action)));
        assertThat(extracted.summary()).isEqualTo("我选好了");
    }

    /** 没有动作或形状不对时返回 null，按普通消息处理 */
    @Test
    void missingOrMalformedActionReturnsNull() {
        assertThat(A2uiActionInput.extract(null)).isNull();
        assertThat(A2uiActionInput.extract(Map.of())).isNull();
        assertThat(A2uiActionInput.extract(forwardedWith(Map.of("userAction", Map.of())))).isNull();
        assertThat(A2uiActionInput.extract(forwardedWith(Map.of()))).isNull();
        assertThat(A2uiActionInput.extract(Map.of(A2uiActionInput.FORWARDED_PROP, "不是对象"))).isNull();
    }

    /** 超过 16 KB 的动作按 400 拒绝 */
    @Test
    void oversizedActionIsRejectedAsBadRequest() {
        Map<String, Object> action = Map.of("name", "big", "context",
                Map.of("blob", "x".repeat(17 * 1024)));
        assertThatThrownBy(() -> A2uiActionInput.extract(forwardedWith(Map.of("userAction", action))))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(ErrorCode.ACTION_TOO_LARGE));
    }
}
