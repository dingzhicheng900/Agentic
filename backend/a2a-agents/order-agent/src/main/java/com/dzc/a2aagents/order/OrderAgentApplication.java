package com.dzc.a2aagents.order;

import com.dzc.a2aagents.spi.AppEnv;
import io.github.cdimascio.dotenv.Dotenv;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** 订单查询 Agent 入口：导出 backend/agent/.env 后启动，端口 18101。 */
@SpringBootApplication(scanBasePackages = "com.dzc.a2aagents")
public class OrderAgentApplication {

    public static void main(String[] args) {
        Dotenv dotenv = AppEnv.load();
        AppEnv.exportAllToSystemProperties(dotenv);
        AppEnv.normalizeOpenAiBaseUrl(dotenv);
        SpringApplication.run(OrderAgentApplication.class, args);
    }
}
