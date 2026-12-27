package com.dzc.expressagent;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/** 快递小助入口，默认端口 18083。 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class ExpressAgentApplication {

    public static void main(String[] args) {
        SpringApplication.run(ExpressAgentApplication.class, args);
    }
}
