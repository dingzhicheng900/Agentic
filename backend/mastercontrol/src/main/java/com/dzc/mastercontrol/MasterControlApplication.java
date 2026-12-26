package com.dzc.mastercontrol;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class MasterControlApplication {

    public static void main(String[] args) {
        SpringApplication.run(MasterControlApplication.class, args);
    }
}
