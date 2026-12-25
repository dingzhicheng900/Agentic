package com.dzc.webagent.support;

import io.agentscope.extensions.model.openai.OpenAIChatModel;
import io.agentscope.harness.agent.HarnessAgent;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;
import java.util.UUID;

/**
 * 集成测试基座：真实 PostgreSQL 的随机独立 schema + 临时 AgentScope 数据目录，
 * 替换掉 AgentScope 两个重型 bean（HarnessAgent/OpenAIChatModel 的装配读 .env，测试不依赖真实配置）。
 * 各测试类共享同一个缓存的 Spring 上下文与同一个测试 schema。
 */
@SpringBootTest
@AutoConfigureMockMvc
public abstract class BaseIntegrationTest {

    private static final Logger LOG = LoggerFactory.getLogger(BaseIntegrationTest.class);

    // 保留测试工作目录，避免 Windows 下文件句柄导致 TempDir 删除失败；残留目录交给系统临时目录清理
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path tempDir;

    private static final TestDatabase TEST_DATABASE = TestDatabase.prepare();

    @MockitoBean
    protected HarnessAgent harnessAgent;

    @MockitoBean
    protected OpenAIChatModel openAiChatModel;

    @DynamicPropertySource
    static void testProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> TEST_DATABASE.properties.getProperty("url"));
        registry.add("spring.datasource.hikari.schema", () -> TEST_DATABASE.schema);
        registry.add("spring.datasource.username", () -> TEST_DATABASE.properties.getProperty("user"));
        registry.add("spring.datasource.password", () -> TEST_DATABASE.properties.getProperty("password"));
        registry.add("webagent.data-dir", () -> tempDir.toAbsolutePath().toString());
        // main() 在测试里不会执行，JWT 密钥走测试属性
        registry.add("sa-token.jwt-secret-key", () -> "test-secret-0123456789abcdef");
    }

    /**
     * 只连接 WEBAGENT_TEST_DATABASE_* 指定的测试 PostgreSQL（默认本机 agent 库），不读取 agent/.env。
     * 每次测试 JVM 创建随机 schema，退出时只删除自己创建的 schema，绝不碰 public 或既有业务表。
     */
    private static final class TestDatabase {
        private final Properties properties = new Properties();
        private final String schema = "webagent_test_" + UUID.randomUUID().toString().replace("-", "");

        private static TestDatabase prepare() {
            TestDatabase database = new TestDatabase();
            database.properties.setProperty("url", setting("WEBAGENT_TEST_DATABASE_URL",
                    "webagent.test.database.url", "jdbc:postgresql://127.0.0.1:5432/agent"));
            database.properties.setProperty("user", setting("WEBAGENT_TEST_DATABASE_USERNAME",
                    "webagent.test.database.username", "postgres"));
            String password = setting("WEBAGENT_TEST_DATABASE_PASSWORD", "webagent.test.database.password", null);
            if (password == null) {
                throw new IllegalStateException("集成测试需要 WEBAGENT_TEST_DATABASE_PASSWORD（或 -Dwebagent.test.database.password）；"
                        + "测试不会读取 agent/.env，也不要将密码写入受版本控制的文件");
            }
            database.properties.setProperty("password", password);

            try (Connection connection = database.connect(); Statement statement = connection.createStatement()) {
                statement.executeUpdate("CREATE SCHEMA " + database.schema);
            } catch (SQLException e) {
                throw new IllegalStateException("无法创建 PostgreSQL 测试 schema " + database.schema
                        + "，请检查 WEBAGENT_TEST_DATABASE_* 配置", e);
            }
            Runtime.getRuntime().addShutdownHook(new Thread(() -> database.drop(), "webagent-test-db-cleanup"));
            return database;
        }

        private Connection connect() throws SQLException {
            return DriverManager.getConnection(properties.getProperty("url"), properties);
        }

        private void drop() {
            try (Connection connection = connect(); Statement statement = connection.createStatement()) {
                statement.executeUpdate("DROP SCHEMA " + schema + " CASCADE");
            } catch (SQLException e) {
                LOG.warn("测试 schema 清理失败：{}（只影响本次测试 schema）", schema, e);
            }
        }
    }

    private static String setting(String environmentKey, String systemPropertyKey, String defaultValue) {
        String value = System.getenv(environmentKey);
        if (value == null) {
            value = System.getProperty(systemPropertyKey);
        }
        return value == null ? defaultValue : value;
    }
}
