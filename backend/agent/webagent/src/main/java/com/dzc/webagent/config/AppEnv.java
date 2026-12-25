package com.dzc.webagent.config;

import io.github.cdimascio.dotenv.Dotenv;
import io.github.cdimascio.dotenv.DotenvEntry;
import lombok.experimental.UtilityClass;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * .env 读取与目录定位，移植自 quickstart 的 {@code EnvConfigs}。
 * 与 CLI 版的区别：配置缺失不 {@code System.exit}，由调用方（AgentConfig 装配）抛异常让 Spring 启动失败。
 */
@UtilityClass
public class AppEnv {

    /** 系统属性名：.env 所在目录（spring-boot:run 由插件注入 env.dir=agent/） */
    public static final String ENV_DIR_PROPERTY = "env.dir";
    /** 系统属性名：AgentScope 数据目录（workspace/state 与日志在里面；web 业务数据存 PostgreSQL） */
    public static final String DATA_DIR_PROPERTY = "webagent.data-dir";

    public static Dotenv load() {
        // dotenv-java 的 get() 先查宿主环境变量、再查 .env 文件；文件缺失不报错。
        // 缓存单实例：main() 启动时加载一次，AgentConfig 的 @Bean 复用同一份
        if (cached == null) {
            cached = Dotenv.configure().directory(envDir()).ignoreIfMissing().load();
        }
        return cached;
    }

    private static volatile Dotenv cached;

    /**
     * 把 .env 的全部键导出为系统属性，让 application.yml 里任何 ${KEY} 占位符都能引用 .env。
     * 这就是本项目「yml 加载 .env」的实现方式：Spring Boot 原生不支持 .env，
     * spring.config.import 又按工作目录解析路径（会踩 IDEA 直跑的坑），不如统一走系统属性。
     * 宿主环境变量优先（dotenv-java 的 entries 不含覆盖宿主已有同名环境变量的值时要跳过，避免倒挂）。
     */
    public static void exportAllToSystemProperties(Dotenv dotenv) {
        for (DotenvEntry entry : dotenv.entries()) {
            if (System.getProperty(entry.getKey()) == null && System.getenv(entry.getKey()) == null) {
                System.setProperty(entry.getKey(), entry.getValue());
            }
        }
    }

    /**
     * .env 所在目录：优先系统属性 env.dir（spring-boot:run 注入 agent/）；
     * 否则从本类加载位置（target/classes 或 jar）逐级向上找最近的 .env（兼容 IDEA 直跑，工作目录可能是仓库根）；
     * 都没有退回 user.dir。
     */
    public static String envDir() {
        String prop = System.getProperty(ENV_DIR_PROPERTY);
        if (notBlank(prop)) {
            return prop;
        }
        Path dir = locateEnvDir();
        return dir != null ? dir.toString() : System.getProperty("user.dir");
    }

    /** 从类加载位置逐级向上找最近的含 .env 的目录；找不到返回 null */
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
            // 拿不到类加载位置时走 user.dir 兜底
        }
        return null;
    }

    /**
     * AgentScope 数据目录：优先系统属性 -Dwebagent.data-dir，其次 .env 的 WEBAGENT_DATA_DIR；
     * 默认 {@code agent/webagent-data/}（相对 .env 所在目录，保证 IDEA 直跑与命令行跑落点一致）。
     */
    public static Path dataDir(Dotenv dotenv) {
        String prop = System.getProperty(DATA_DIR_PROPERTY);
        if (notBlank(prop)) {
            return Paths.get(prop);
        }
        String env = dotenv.get("WEBAGENT_DATA_DIR");
        if (notBlank(env)) {
            return Paths.get(env);
        }
        return Paths.get(envDir()).resolve("webagent-data");
    }

    /**
     * JWT 签名密钥：SA_TOKEN_JWT_SECRET_KEY 可配；缺省随机生成。
     * Sa-Token Simple 模式会话本就在内存（重启即失效），随机密钥的代价为零；
     * 将来换 sa-token-redis 持久化会话时必须改为显式配置，否则重启后旧 token 无法校验。
     */
    public static String jwtSecretKey(Dotenv dotenv) {
        String key = dotenv.get("SA_TOKEN_JWT_SECRET_KEY");
        if (notBlank(key)) {
            return key;
        }
        byte[] raw = new byte[32];
        new SecureRandom().nextBytes(raw);
        return HexFormat.of().formatHex(raw);
    }

    public static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    public static String firstNonBlank(String a, String b) {
        return notBlank(a) ? a : b;
    }
}
