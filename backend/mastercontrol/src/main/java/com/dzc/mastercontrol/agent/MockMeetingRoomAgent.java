package com.dzc.mastercontrol.agent;

final class MockMeetingRoomAgent {

    String query(String attendees) {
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
