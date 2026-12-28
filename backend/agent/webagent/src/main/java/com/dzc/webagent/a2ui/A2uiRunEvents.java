package com.dzc.webagent.a2ui;

import io.agentscope.core.agui.event.AguiEvent;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Flux;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 一次运行一个实例：包住 AG-UI 事件流，在 A2UI 工具调用的 TOOL_CALL_END 之后插入一帧
 * ACTIVITY_SNAPSHOT（activityType = a2ui-surface，内容是官方规范原样的 createSurface 操作），
 * 同时把下发的画面记进 records 供落库。
 * 在 TOOL_CALL_END 插入而不等工具结果：此时参数已收齐，校验器与工具用的是同一个，结论必然一致；
 * 工具结果只是给模型的确认。校验不通过不再静默丢帧：改发固定模板的失败提示卡（A2uiSurfaces.failure），
 * 每个画面位置都有可见结果、失败也留痕可追溯；模型仍从工具返回里拿同样的错误去重写。
 */
@Slf4j
public class A2uiRunEvents {

    /** 注册为独立展示界面的两个后端工具名 */
    public static final Set<String> A2UI_TOOLS = Set.of("ask_user", "render_a2ui");

    /** 失败提示卡上原因文本的最大长度（卡片可读性考虑） */
    private static final int MAX_REASON = 200;

    private final A2uiValidator validator;
    /** toolCallId → 工具名（ToolCallStart 记下） */
    private final Map<String, String> toolNames = new HashMap<>();
    /** toolCallId → 已累积的参数 JSON（ToolCallArgs 逐段拼） */
    private final Map<String, StringBuilder> args = new HashMap<>();
    private final List<A2uiSurfaces.Rendered> records = new ArrayList<>();

    public A2uiRunEvents(A2uiValidator validator) {
        this.validator = validator;
    }

    /** 本轮下发的画面记录（含失败提示卡，事件流结束后由 ChatService 持久化） */
    public synchronized List<A2uiSurfaces.Rendered> records() {
        return new ArrayList<>(records);
    }

    /** 包住事件流：concatMap 顺序转换，一个事件出 1..2 个事件 */
    public Flux<AguiEvent> attach(Flux<AguiEvent> upstream) {
        return upstream.concatMap(event -> {
            if (event instanceof AguiEvent.ToolCallStart start) {
                toolNames.put(start.toolCallId(), start.toolCallName());
            } else if (event instanceof AguiEvent.ToolCallArgs toolCallArgs) {
                args.computeIfAbsent(toolCallArgs.toolCallId(), id -> new StringBuilder())
                        .append(toolCallArgs.delta());
            } else if (event instanceof AguiEvent.ToolCallEnd end) {
                String name = toolNames.remove(end.toolCallId());
                String argsJson = popArgs(end.toolCallId());
                if (name != null && A2UI_TOOLS.contains(name)) {
                    AguiEvent.ActivitySnapshot snapshot = snapshot(end, name, argsJson);
                    if (snapshot != null) {
                        return Flux.just(event, snapshot);
                    }
                }
            }
            return Flux.just(event);
        });
    }

    /** 参数收齐：构造画面 → 校验；任何失败都落到固定兜底提示卡，不再静默丢帧 */
    private AguiEvent.ActivitySnapshot snapshot(AguiEvent.ToolCallEnd end, String name, String argsJson) {
        A2uiSurfaces.Rendered rendered = render(end, name, argsJson);
        if (rendered == null) {
            return null;
        }
        // 正式画面与失败提示卡都记档：失败位置在历史里同样可见（画面按轮次留痕）
        records.add(rendered);
        Map<String, Object> content = new HashMap<>();
        content.put("toolCallId", end.toolCallId());
        content.put("toolName", name);
        content.put("surfaceId", rendered.surfaceId());
        content.put("catalogId", A2uiSurfaces.catalogIdOf(rendered));
        content.put("a2ui_operations", rendered.operations());
        return new AguiEvent.ActivitySnapshot(end.threadId(), end.runId(),
                "a2ui-surface-" + end.toolCallId(), "a2ui-surface", content, true);
    }

    /** 画面构造：成功返回正式画面；参数/校验失败返回兜底提示卡；仅模板自身非法（代码 bug）返回 null */
    private A2uiSurfaces.Rendered render(AguiEvent.ToolCallEnd end, String name, String argsJson) {
        if (argsJson == null) {
            log.warn("工具 {}（{}）参数缺失，下发失败提示卡", name, end.toolCallId());
            return fallback(end, name, "工具参数缺失，未能生成画面。");
        }
        try {
            JsonMapper mapper = JsonMapper.builder().build();
            JsonNode parsed = mapper.readTree(argsJson);
            if ("ask_user".equals(name)) {
                String question = parsed.path("question").asString();
                if (question.isBlank()) {
                    // 与 AskUserTool 的参数预检一致：缺问题就没有可显示的提问卡
                    log.info("工具 ask_user（{}）缺少 question 参数，下发失败提示卡", end.toolCallId());
                    return fallback(end, name, "提问卡片缺少 question 参数，未能生成画面。");
                }
                return validated(end, name, A2uiSurfaces.askUser(end.toolCallId(), question,
                        strings(parsed.path("options"))));
            }
            JsonNode components = parsed.path("components");
            if (!components.isArray()) {
                // 与 RenderA2uiTool 的参数预检一致：components 缺失或不是数组就没有画面可显示
                log.info("工具 render_a2ui（{}）缺少 components 数组，下发失败提示卡", end.toolCallId());
                return fallback(end, name, "画面缺少 components 数组，未能生成画面。");
            }
            return validated(end, name, A2uiSurfaces.renderA2ui(end.toolCallId(), components,
                    nullIfMissing(parsed.path("dataModel"))));
        } catch (RuntimeException e) {
            log.warn("工具 {}（{}）参数解析失败，下发失败提示卡：{}", name, end.toolCallId(), e.getMessage());
            return fallback(end, name, "工具参数解析失败，未能生成画面。");
        }
    }

    /**
     * 校验正式画面：通过原样返回；不通过返回兜底提示卡（原因取全部错误，超长截断）。
     * 与工具返回一致的结论记到日志；模型从工具结果里拿同样的错误去重写。
     */
    private A2uiSurfaces.Rendered validated(AguiEvent.ToolCallEnd end, String name, A2uiSurfaces.Rendered rendered) {
        JsonMapper mapper = JsonMapper.builder().build();
        JsonNode message = mapper.valueToTree(rendered.operations().getFirst());
        List<String> errors = validator.validate(message);
        if (errors.isEmpty()) {
            return rendered;
        }
        log.info("工具 {}（{}）画面未通过校验（{} 项），下发失败提示卡：{}", name, end.toolCallId(),
                errors.size(), String.join("；", errors));
        return fallback(end, name, "报文未通过校验：" + truncate(String.join("；", errors)));
    }

    /** 兜底提示卡：与正式画面同一构造与校验器；模板非法属于代码 bug，只记错误日志、不下发 */
    private A2uiSurfaces.Rendered fallback(AguiEvent.ToolCallEnd end, String name, String reason) {
        A2uiSurfaces.Rendered card = A2uiSurfaces.failure(end.toolCallId(), name, reason);
        JsonMapper mapper = JsonMapper.builder().build();
        List<String> errors = validator.validate(mapper.valueToTree(card.operations().getFirst()));
        if (!errors.isEmpty()) {
            log.error("工具 {}（{}）失败提示卡未通过校验（不应发生，检查 A2uiSurfaces.failure 模板）：{}",
                    name, end.toolCallId(), String.join("；", errors));
            return null;
        }
        return card;
    }

    /** 失败原因截断：卡片文本可读性考虑 */
    private static String truncate(String text) {
        return text.length() > MAX_REASON ? text.substring(0, MAX_REASON) + "…" : text;
    }

    private String popArgs(String toolCallId) {
        StringBuilder buffer = args.remove(toolCallId);
        String json = buffer == null ? null : buffer.toString();
        if (json != null && json.isBlank()) {
            return null;
        }
        return json;
    }

    private static List<String> strings(JsonNode options) {
        List<String> list = new ArrayList<>();
        if (options.isArray()) {
            options.forEach(item -> {
                if (item.isString()) {
                    list.add(item.asString());
                }
            });
        }
        return list;
    }

    private static JsonNode nullIfMissing(JsonNode node) {
        return node.isMissingNode() || node.isNull() ? null : node;
    }
}
