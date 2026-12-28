package com.dzc.expressagent.config;

import org.a2aproject.sdk.server.config.A2AConfigProvider;
import org.jspecify.annotations.NonNull;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

/** 读 SDK 自带的 a2a-defaults.properties 并覆盖授权开关；用本类的 ClassLoader 加载，不依赖线程上下文类加载器。 */
public class ExpressAgentConfigProvider implements A2AConfigProvider {

    /** SDK 默认 fail-closed：无授权器一律拒绝；本服务是本机匿名演示，显式改 fail-open。 */
    static final String AUTHORIZATION_REQUIRED_KEY = "a2a.authorization.required";

    private final Map<String, String> defaults = new HashMap<>();

    public ExpressAgentConfigProvider() {
        try {
            Enumeration<URL> resources =
                    ExpressAgentConfigProvider.class.getClassLoader().getResources("META-INF/a2a-defaults.properties");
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
    public @NonNull String getValue(@NonNull String key) {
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
    public @NonNull Optional<String> getOptionalValue(@NonNull String key) {
        if (AUTHORIZATION_REQUIRED_KEY.equals(key)) {
            return Optional.of("false");
        }
        return Optional.ofNullable(defaults.get(key));
    }
}
