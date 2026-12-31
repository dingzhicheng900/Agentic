package com.dzc.webagent;

import com.dzc.webagent.config.AppEnv;
import io.github.cdimascio.dotenv.Dotenv;
import lombok.extern.slf4j.Slf4j;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 网页版通用 agent 入口。启动顺序：读 .env → 定 AgentScope 数据目录并建子目录 → 写系统属性 → SpringApplication.run。
 * 数据目录收拢 AgentScope workspace、state 与日志文件，环境变量/系统属性可覆盖（见 AppEnv）；web 层业务数据存 PostgreSQL。
 */
@Slf4j
@SpringBootApplication
@MapperScan({"com.dzc.webagent.mapper", "com.dzc.meetingroom.mapper"})
public class WebAgentApplication {

    public static void main(String[] args) throws IOException {
        Dotenv dotenv = AppEnv.load();
        // .env 全键导出为系统属性：application.yml 里可用 ${KEY} 引用 .env 的任何值
        AppEnv.exportAllToSystemProperties(dotenv);

        // AgentScope 数据目录：workspace 与日志通过属性引用它；web 层数据库连接由 .env 的 WEBAGENT_DB_* 决定
        Path dataDir = AppEnv.dataDir(dotenv).toAbsolutePath();
        System.setProperty("webagent.data-dir", dataDir.toString());
        Files.createDirectories(dataDir.resolve("workspace"));

        // 日志落盘位置（application.yml 的 logging.file.name 引用；logback 自动建目录）。
        // 测试不经过 main()，属性缺失时占位符为空 = 只出控制台
        System.setProperty("webagent.log-file", dataDir.resolve("logs").resolve("webagent.log").toString());

        // AgentScope 默认把会话状态写到 ~/.agentscope/state，收进数据目录统一管理
        System.setProperty("agentscope.state.home", dataDir.resolve("state").toAbsolutePath().toString());

        String jwtSecret = AppEnv.jwtSecretKey(dotenv);
        System.setProperty("sa-token.jwt-secret-key", jwtSecret);
        if (AppEnv.notBlank(dotenv.get("SA_TOKEN_JWT_SECRET_KEY"))) {
            log.info("JWT 密钥来自 SA_TOKEN_JWT_SECRET_KEY 配置");
        } else {
            log.warn("SA_TOKEN_JWT_SECRET_KEY 未配置，本次启动随机生成 JWT 密钥（重启后所有登录失效）；长期使用请显式配置");
        }

        log.info("AgentScope 数据目录：{}", dataDir);
        // .env 由 AppEnv.load() 缓存单例；AgentConfig 的 @Bean dotenv() 注入的正是同一实例
        SpringApplication.run(WebAgentApplication.class, args);
    }
}
