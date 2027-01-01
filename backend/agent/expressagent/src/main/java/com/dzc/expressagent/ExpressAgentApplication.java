package com.dzc.expressagent;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.mybatis.spring.annotation.MapperScan;

/** 快递小助入口，默认端口 18083。 */
@SpringBootApplication
@ConfigurationPropertiesScan
@MapperScan("com.dzc.expressagent.express.mapper")
public class ExpressAgentApplication {

    public static void main(String[] args) {
        SpringApplication.run(ExpressAgentApplication.class, args);
    }
}
