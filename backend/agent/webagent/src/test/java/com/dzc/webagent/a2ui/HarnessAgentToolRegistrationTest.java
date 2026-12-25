package com.dzc.webagent.a2ui;

import io.agentscope.extensions.model.openai.OpenAIChatModel;
import io.agentscope.harness.agent.HarnessAgent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 验收 5：注册 ask_user / render_a2ui 后，HarnessAgent 的内置工具仍在；构建后经 getToolkit() 注册即可，
 * 不需要在 builder 里自带 Toolkit（那样有覆盖内置工具的风险）。
 */
class HarnessAgentToolRegistrationTest {

    // cleanup=NEVER：Windows 下 agent 可能持有文件句柄，自动清理会抛异常
    @TempDir(cleanup = CleanupMode.NEVER)
    Path tempDir;

    @Test
    void registeringA2uiToolsKeepsBuiltinTools() {
        HarnessAgent agent = HarnessAgent.builder()
                .name("toolkit-check")
                .model(mock(OpenAIChatModel.class))
                .workspace(tempDir.resolve("workspace"))
                .build();

        Set<String> before = agent.getToolkit().getToolNames();
        // harness 自带 workspace 工具（read_file / write_file / execute 等），先确认不是空 toolkit
        assertThat(before).isNotEmpty();

        A2uiCatalog catalog = new A2uiCatalog();
        A2uiValidator validator = new A2uiValidator(catalog);
        agent.getToolkit().registerAgentTool(new AskUserTool(validator));
        agent.getToolkit().registerAgentTool(new RenderA2uiTool(catalog, validator));

        Set<String> after = agent.getToolkit().getToolNames();
        assertThat(after).contains("ask_user", "render_a2ui");
        assertThat(after).containsAll(before);
        agent.close();
    }
}
