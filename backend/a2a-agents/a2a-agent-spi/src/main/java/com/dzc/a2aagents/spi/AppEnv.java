package com.dzc.a2aagents.spi;

import io.github.cdimascio.dotenv.Dotenv;
import io.github.cdimascio.dotenv.DotenvEntry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** 读取 backend/agent/.env 并导出为系统属性；宿主环境变量优先，沿用 expressagent 的加载方式。 */
public final class AppEnv {

    public static final String ENV_DIR_PROPERTY = "a2aagents.env-dir";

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
        Path fromCodeSource = searchUp(codeSourceDir());
        if (fromCodeSource != null) {
            return fromCodeSource;
        }
        // fat jar 的 code source 是 jar 内嵌套 URL，退回从工作目录向上查找。
        return searchUp(Paths.get(System.getProperty("user.dir")));
    }

    private static Path codeSourceDir() {
        try {
            Path location = Paths.get(AppEnv.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return Files.isRegularFile(location) ? location.getParent() : location;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Path searchUp(Path start) {
        Path dir = start;
        while (dir != null) {
            if (Files.exists(dir.resolve(".env"))) {
                return dir;
            }
            // 三个 Agent 位于 backend/a2a-agents/<agent>，复用 backend/agent/.env。
            if (Files.exists(dir.resolve("agent").resolve(".env"))) {
                return dir.resolve("agent");
            }
            if (Files.exists(dir.resolve("backend").resolve("agent").resolve(".env"))) {
                return dir.resolve("backend").resolve("agent");
            }
            dir = dir.getParent();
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
