package com.dzc.meetingroom;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** 提示词契约：确保缺失信息、时区、备选和不得编造都有明确约束。 */
class MeetingRoomPromptContractTest {

    @Test
    void subagentPromptCoversRequiredClarificationAndSafetyRules() throws IOException {
        String prompt;
        try (var in = getClass().getResourceAsStream("/prompts/subagents/meeting-room-assistant.md")) {
            assertThat(in).isNotNull();
            prompt = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertThat(prompt).contains(
                "Asia/Shanghai",
                "JVM 默认时区",
                "结束时间",
                "日期",
                "人数",
                "预订编号",
                "显式备选",
                "查询有房不等于自动预订",
                "不能凭记忆编造",
                "SOURCE_FAILURE");
    }
}
