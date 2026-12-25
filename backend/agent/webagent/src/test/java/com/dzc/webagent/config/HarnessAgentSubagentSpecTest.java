package com.dzc.webagent.config;

import io.agentscope.extensions.model.openai.OpenAIChatModel;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.middleware.SubagentEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 验证子任务 spec 播种和发现，会议室工具权限与跨轮续接另见 MeetingRoomDelegationTest。
 */
class HarnessAgentSubagentSpecTest {

    // cleanup=NEVER：Windows 下 agent 可能持有文件句柄，自动清理会抛异常
    @TempDir(cleanup = CleanupMode.NEVER)
    Path tempDir;

    @Test
    void seededResearcherSpecIsDiscoveredByHarness() {
        Path workspace = tempDir.resolve("workspace");
        AgentConfig.seedWorkspace(workspace);

        // 母版落盘：主 agent 人设 + 子 agent spec（文件名即 agent_id）
        assertThat(workspace.resolve("AGENTS.md")).exists();
        assertThat(workspace.resolve("subagents").resolve("researcher.md")).exists();
        assertThat(workspace.resolve("subagents").resolve("meeting-room-assistant.md")).exists();

        List<SubagentEntry> entries = HarnessAgent.builder()
                .name("spec-check")
                .model(mock(OpenAIChatModel.class))
                .workspace(workspace)
                .buildSubagentEntries(workspace);
        assertThat(entries).extracting(SubagentEntry::name)
                .contains("researcher", "meeting-room-assistant", "general-purpose");
        assertThat(entries).filteredOn(entry -> entry.name().equals("researcher"))
                .allSatisfy(entry -> assertThat(entry.description()).isNotBlank());
    }
}
