package com.dzc.expressagent.config;

import io.github.cdimascio.dotenv.Dotenv;
import io.github.cdimascio.dotenv.DotenvEntry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** 读取 agent/.env 并导出为系统属性；宿主环境变量优先。 */
public final class AppEnv {

    public static final String ENV_DIR_PROPERTY = "expressagent.env-dir";

    private static volatile Dotenv cached;

    private AppEnv() {
    }

    public static Dotenv load() {
        if (cached == null) {
            synchronized (AppEnv.class) {
                if (cached == null) {
                    cached = Dotenv.configure()
                            .directory(envDir())
                            .ignoreIfMissing()
                            .load();
                }
            }
        }
        return cached;
    }

    public static void exportAllToSystemProperties(Dotenv dotenv) {
        for (DotenvEntry entry : dotenv.entries()) {
            if (System.getProperty(entry.getKey()) == null && System.getenv(entry.getKey()) == null) {
                System.setProperty(entry.getKey(), entry.getValue());
            }
        }
    }

    public static String envDir() {
        String configured = System.getProperty(ENV_DIR_PROPERTY);
        if (notBlank(configured)) {
            return configured;
        }
        Path dir = locateEnvDir();
        return dir != null ? dir.toString() : System.getProperty("user.dir");
    }

    private static Path locateEnvDir() {
        try {
            Path location = Paths.get(AppEnv.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path dir = Files.isRegularFile(location) ? location.getParent() : location;
            while (dir != null) {
                if (Files.exists(dir.resolve(".env"))) {
                    return dir;
                }
                dir = dir.getParent();
            }
        } catch (Exception ignored) {
            // 类加载位置不可用时退回 user.dir。
        }
        return null;
    }

    /** 只去掉 OPENAI_BASE_URL 末尾斜杠；Spring AI 2.1 的 OpenAI SDK 需要保留路径里的版本段。 */
    public static void normalizeOpenAiBaseUrl(Dotenv dotenv) {
        String configured = dotenv.get("OPENAI_BASE_URL");
        if (!notBlank(configured)) {
            return;
        }
        String normalized = configured.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        System.setProperty("spring.ai.openai.base-url", normalized);
    }

    public static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
