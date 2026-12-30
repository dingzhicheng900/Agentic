package com.dzc.a2aagents.order;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** 订单查询 Agent 入口：application.yml 导入 backend/agent/.env 后启动，端口 18101。 */
@SpringBootApplication(scanBasePackages = "com.dzc.a2aagents")
public class OrderAgentApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderAgentApplication.class, args);
    }
}
