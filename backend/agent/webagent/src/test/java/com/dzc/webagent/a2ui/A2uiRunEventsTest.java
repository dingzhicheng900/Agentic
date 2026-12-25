package com.dzc.webagent.a2ui;

import io.agentscope.core.agui.event.AguiEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A2uiRunEvents：工具调用事件流里插入 ACTIVITY_SNAPSHOT 快照帧；
 * 校验不通过不插帧；非 A2UI 工具原样透传；records 收集成功下发的画面。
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
        assertThat((Object) snapshot.content().get("a2ui_operations")).isInstanceOf(List.class);
        // 画面记录也进了 records，供落库
        assertThat(runEvents.records()).hasSize(1);
        assertThat(runEvents.records().getFirst().toolCallId()).isEqualTo("call_1");
        assertThat(runEvents.records().getFirst().surfaceId()).isEqualTo(A2uiSurfaces.surfaceIdFor("call_1"));
    }

    /** 校验不通过：不插帧、不记档，事件流保持原样（ask_user 缺 question，固定版式无从谈起） */
    @Test
    void invalidMessageSkipsSnapshot() {
        List<AguiEvent> out = collect(
                start("call_bad", "ask_user"),
                args("call_bad", "{\"options\":[\"甲\"]}"),
                end("call_bad"));

        assertThat(out).hasSize(3);
        assertThat(out.get(2)).isInstanceOf(AguiEvent.ToolCallEnd.class);
        assertThat(runEvents.records()).isEmpty();
    }

    /** render_a2ui 缺 components 数组：同样不插帧 */
    @Test
    void renderA2uiWithoutComponentsSkipsSnapshot() {
        List<AguiEvent> out = collect(
                start("call_nc", "render_a2ui"),
                args("call_nc", "{\"dataModel\":{\"a\":1}}"),
                end("call_nc"));

        assertThat(out).hasSize(3);
        assertThat(runEvents.records()).isEmpty();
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
