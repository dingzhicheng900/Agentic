package com.dzc.a2aagents.meetingroom;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** 会议室查询 Agent 入口：application.yml 导入 backend/agent/.env 后启动，端口 18121。 */
@SpringBootApplication(scanBasePackages = "com.dzc.a2aagents")
public class MeetingRoomAgentApplication {

    public static void main(String[] args) {
        SpringApplication.run(MeetingRoomAgentApplication.class, args);
    }
}
