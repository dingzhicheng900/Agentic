package com.dzc.expressagent;

import com.dzc.expressagent.config.AppEnv;
import io.github.cdimascio.dotenv.Dotenv;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/** 快递小助入口：导出 agent/.env 后启动，端口 18083。 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class ExpressAgentApplication {

    public static void main(String[] args) {
        Dotenv dotenv = AppEnv.load();
        AppEnv.exportAllToSystemProperties(dotenv);
        AppEnv.normalizeOpenAiBaseUrl(dotenv);
        SpringApplication.run(ExpressAgentApplication.class, args);
    }
}
