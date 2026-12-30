package com.dzc.a2aagents.express;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** 快递查询 Agent 入口：application.yml 导入 backend/agent/.env 后启动，端口 18111。 */
@SpringBootApplication(scanBasePackages = "com.dzc.a2aagents")
public class ExpressAgentApplication {

    public static void main(String[] args) {
        SpringApplication.run(ExpressAgentApplication.class, args);
    }
}
