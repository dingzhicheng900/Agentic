package com.dzc.a2aagents.meetingroom.agent;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

/** 会议室查询工具：数据与 mastercontrol 原 MockMeetingRoomAgent 保持一致。 */
@Slf4j
@Service
public class MeetingRoomTools {

    @Tool(description = "按参会人数查询可用会议室；人数非法或超过上限时返回提示。")
    public String queryMeetingRoom(@ToolParam(description = "参会人数，1 到 9999 之间的整数，例如 10") String attendees) {
        String result = describe(attendees == null ? "" : attendees.strip());
        log.info("查询会议室完成 attendees={} result={}", attendees, result);
        return result;
    }

    private static String describe(String attendees) {
        if (!attendees.matches("[1-9][0-9]{0,3}")) {
            return "请提供 1 到 9999 之间的参会人数。";
        }
        int count = Integer.parseInt(attendees);
        if (count <= 6) {
            return "可容纳这些人数的会议室有松厅（6 人）和竹厅（12 人）。未查询具体时段。";
        }
        if (count <= 12) {
            return "竹厅可容纳 12 人。未查询具体时段。";
        }
        return "没有符合人数要求的会议室。";
    }
}
