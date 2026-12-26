package com.dzc.a2aagents.protocol100;

import org.a2aproject.sdk.server.config.A2AConfigProvider;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

/** 读 SDK 自带的 a2a-defaults.properties 并覆盖授权开关；本机匿名演示显式 fail-open。 */
public class A2a100ConfigProvider implements A2AConfigProvider {

    static final String AUTHORIZATION_REQUIRED_KEY = "a2a.authorization.required";

    private final Map<String, String> defaults = new HashMap<>();

    public A2a100ConfigProvider() {
        try {
            Enumeration<URL> resources =
                    A2a100ConfigProvider.class.getClassLoader().getResources("META-INF/a2a-defaults.properties");
            while (resources.hasMoreElements()) {
                try (InputStream in = resources.nextElement().openStream()) {
                    Properties props = new Properties();
                    props.load(in);
                    props.forEach((key, value) -> defaults.putIfAbsent(String.valueOf(key), String.valueOf(value)));
                }
            }
        } catch (IOException exception) {
            throw new IllegalStateException("无法读取 META-INF/a2a-defaults.properties", exception);
        }
    }

    @Override
    public String getValue(String key) {
        if (AUTHORIZATION_REQUIRED_KEY.equals(key)) {
            return "false";
        }
        String value = defaults.get(key);
        if (value == null) {
            throw new IllegalArgumentException("No default configuration value found for: " + key);
        }
        return value;
    }

    @Override
    public Optional<String> getOptionalValue(String key) {
        if (AUTHORIZATION_REQUIRED_KEY.equals(key)) {
            return Optional.of("false");
        }
        return Optional.ofNullable(defaults.get(key));
    }
}
