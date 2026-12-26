package com.dzc.mastercontrol.agent;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Component
public class A2aDelegateTool {

    private final MockOrderAgent order = new MockOrderAgent();
    private final MockExpressAgent express = new MockExpressAgent();
    private final MockMeetingRoomAgent meetingRoom = new MockMeetingRoomAgent();

    // 只有这个方法对模型可见。三个模拟远端相互独立，工具不负责规划调用顺序。
    @Tool(name = "a2a_delegate", description = "委派一次只读查询，返回对应智能体的模拟结果。")
    public String delegate(
            @ToolParam(description = "目标登记名，限 order、express、meeting-room") String agent,
            @ToolParam(description = "order 传订单号，express 传运单号，meeting-room 传参会人数。只传对应的值。") String task) {
        if (agent == null || task == null || task.isBlank()) {
            return "缺少智能体名称或查询参数，请补充信息。";
        }
        return switch (agent) {
            case "order" -> order.query(task.strip());
            case "express" -> express.query(task.strip());
            case "meeting-room" -> meetingRoom.query(task.strip());
            default -> "不支持该智能体，请检查登记名。";
        };
    }
}
