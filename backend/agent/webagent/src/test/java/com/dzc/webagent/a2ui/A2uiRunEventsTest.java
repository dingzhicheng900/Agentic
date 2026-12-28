package com.dzc.webagent.a2ui;

import io.agentscope.core.agui.event.AguiEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A2uiRunEvents：工具调用事件流里插入 ACTIVITY_SNAPSHOT 快照帧；
 * 校验不通过落固定失败提示卡；非 A2UI 工具原样透传；records 收集下发的画面（含失败卡）。
 */
class A2uiRunEventsTest {

    private static final String THREAD = "sess-1";
    private static final String RUN = "run-1";

    private A2uiRunEvents runEvents;

    @BeforeEach
    void setUp() {
        runEvents = new A2uiRunEvents(new A2uiValidator(new A2uiCatalog()));
    }

    private static AguiEvent.ToolCallStart start(String id, String name) {
        return new AguiEvent.ToolCallStart(THREAD, RUN, id, name);
    }

    private static AguiEvent.ToolCallArgs args(String id, String delta) {
        return new AguiEvent.ToolCallArgs(THREAD, RUN, id, delta);
    }

    private static AguiEvent.ToolCallEnd end(String id) {
        return new AguiEvent.ToolCallEnd(THREAD, RUN, id);
    }

    private static AguiEvent.ToolCallResult result(String id, String content) {
        return new AguiEvent.ToolCallResult(THREAD, RUN, "tool", "msg-" + id, id, content);
    }

    private List<AguiEvent> collect(AguiEvent... events) {
        List<AguiEvent> out = new ArrayList<>();
        runEvents.attach(Flux.fromArray(events)).subscribe(out::add);
        return out;
    }

    /** 合法 ask_user：TOOL_CALL_END 之后紧跟一帧 ACTIVITY_SNAPSHOT，类型/字段/内容都符合设计第 8 节 */
    @Test
    void validAskUserInsertsSnapshot() {
        List<AguiEvent> out = collect(
                start("call_1", "ask_user"),
                args("call_1", "{\"question\":\"这周学什么\",\"options\":[\"甲\",\"乙\"]}"),
                end("call_1"),
                result("call_1", "已显示"));

        assertThat(out).hasSize(5);
        assertThat(out.get(2)).isInstanceOf(AguiEvent.ToolCallEnd.class);
        AguiEvent.ActivitySnapshot snapshot = (AguiEvent.ActivitySnapshot) out.get(3);
        assertThat(out.get(4)).isInstanceOf(AguiEvent.ToolCallResult.class);
        assertThat(snapshot.messageId()).isEqualTo("a2ui-surface-call_1");
        assertThat(snapshot.activityType()).isEqualTo("a2ui-surface");
        assertThat(snapshot.replace()).isTrue();
        assertThat(snapshot.threadId()).isEqualTo(THREAD);
        assertThat(snapshot.runId()).isEqualTo(RUN);
        assertThat(snapshot.content().get("toolCallId")).isEqualTo("call_1");
        assertThat(snapshot.content().get("toolName")).isEqualTo("ask_user");
        // 快照元数据：surfaceId/catalogId 直接可读（决策 8），不必从 operations 里挖
        assertThat(snapshot.content().get("surfaceId")).isEqualTo(A2uiSurfaces.surfaceIdFor("call_1"));
        assertThat(snapshot.content().get("catalogId")).isEqualTo(A2uiCatalog.BASIC_CATALOG_ID);
        assertThat((Object) snapshot.content().get("a2ui_operations")).isInstanceOf(List.class);
        // 画面记录也进了 records，供落库
        assertThat(runEvents.records()).hasSize(1);
        assertThat(runEvents.records().getFirst().toolCallId()).isEqualTo("call_1");
        assertThat(runEvents.records().getFirst().surfaceId()).isEqualTo(A2uiSurfaces.surfaceIdFor("call_1"));
    }

    /** 线协议契约（决策 1）：A2UI 1.0 单条 createSurface、components 内联、catalogId 同源 */
    @Test
    void wireContractIsA2ui10InlineCreateSurface() {
        List<AguiEvent> out = collect(
                start("call_c", "render_a2ui"),
                args("call_c", "{\"components\":[{\"id\":\"root\",\"component\":\"Card\",\"child\":\"b\"},"
                        + "{\"id\":\"b\",\"component\":\"Text\",\"text\":\"你好\"}]}"),
                end("call_c"));

        assertThat(out).hasSize(4);
        AguiEvent.ActivitySnapshot snapshot = (AguiEvent.ActivitySnapshot) out.get(3);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> operations =
                (List<Map<String, Object>>) (List<?>) snapshot.content().get("a2ui_operations");
        assertThat(operations).hasSize(1);
        Map<String, Object> message = operations.get(0);
        assertThat(message.get("version")).isEqualTo("1.0");
        @SuppressWarnings("unchecked")
        Map<String, Object> createSurface = (Map<String, Object>) message.get("createSurface");
        assertThat(createSurface.get("surfaceId")).isEqualTo(A2uiSurfaces.surfaceIdFor("call_c"));
        assertThat(createSurface.get("catalogId")).isEqualTo(A2uiCatalog.BASIC_CATALOG_ID);
        assertThat((Object) createSurface.get("components")).isInstanceOf(List.class);
    }

    /** 校验不通过改为下发失败提示卡：位置有可见结果、records 留痕（ask_user 缺 question） */
    @Test
    void invalidAskUserFallsBackToFailureCard() {
        List<AguiEvent> out = collect(
                start("call_bad", "ask_user"),
                args("call_bad", "{\"options\":[\"甲\"]}"),
                end("call_bad"));

        assertThat(out).hasSize(4);
        AguiEvent.ActivitySnapshot snapshot = (AguiEvent.ActivitySnapshot) out.get(3);
        assertThat(snapshot.messageId()).isEqualTo("a2ui-surface-call_bad");
        assertThat(snapshot.content().get("toolName")).isEqualTo("ask_user");
        // 留痕：失败卡按同一 toolCallId 派生 surfaceId，历史可追溯
        assertThat(runEvents.records()).hasSize(1);
        A2uiSurfaces.Rendered card = runEvents.records().getFirst();
        assertThat(card.surfaceId()).isEqualTo(A2uiSurfaces.surfaceIdFor("call_bad"));
        assertThat(card.components())
                .anySatisfy(c -> assertThat(c.get("text")).isEqualTo("界面生成失败"));
    }

    /** render_a2ui 缺 components 数组：同样落失败提示卡，原因里点明缺 components */
    @Test
    void renderA2uiWithoutComponentsFallsBackToFailureCard() {
        List<AguiEvent> out = collect(
                start("call_nc", "render_a2ui"),
                args("call_nc", "{\"dataModel\":{\"a\":1}}"),
                end("call_nc"));

        assertThat(out).hasSize(4);
        assertThat(runEvents.records()).hasSize(1);
        A2uiSurfaces.Rendered card = runEvents.records().getFirst();
        assertThat(card.components()).anySatisfy(c -> {
            Object text = c.get("text");
            assertThat(text).isInstanceOf(String.class);
            assertThat((String) text).contains("components");
        });
    }

    /** 参数完全缺失（没收到任何 args 段）：也落失败提示卡 */
    @Test
    void missingArgsFallsBackToFailureCard() {
        List<AguiEvent> out = collect(
                start("call_na", "render_a2ui"),
                end("call_na"));

        assertThat(out).hasSize(3);
        assertThat(out.get(2)).isInstanceOf(AguiEvent.ActivitySnapshot.class);
        assertThat(runEvents.records()).hasSize(1);
        assertThat(runEvents.records().getFirst().toolCallId()).isEqualTo("call_na");
    }

    /** render_a2ui 也走插入；参数 JSON 分多段到达时照常拼接 */
    @Test
    void renderA2uiWithChunkedArgsInsertsSnapshot() {
        List<AguiEvent> out = collect(
                start("call_2", "render_a2ui"),
                args("call_2", "{\"components\":[{\"id\":\"root\",\"component\":\"Card\",\"chi"),
                args("call_2", "ld\":\"body\"},{\"id\":\"body\",\"component\":\"Column\",\"children\":[\"t\"]},"),
                args("call_2", "{\"id\":\"t\",\"component\":\"Text\",\"text\":\"hi\"}]}"),
                end("call_2"));

        assertThat(out).hasSize(6);
        AguiEvent.ActivitySnapshot snapshot = (AguiEvent.ActivitySnapshot) out.get(5);
        assertThat(snapshot.content().get("toolName")).isEqualTo("render_a2ui");
        assertThat(runEvents.records()).hasSize(1);
    }

    /** 非 A2UI 工具原样透传，不插帧 */
    @Test
    void otherToolsPassThrough() {
        List<AguiEvent> out = collect(
                start("call_x", "read_file"),
                args("call_x", "{\"path\":\"a.md\"}"),
                end("call_x"),
                result("call_x", "ok"));

        assertThat(out).hasSize(4);
        assertThat(runEvents.records()).isEmpty();
    }
}
