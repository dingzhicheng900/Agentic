package com.dzc.knowledge.config;

import com.zaxxer.hikari.HikariDataSource;
import java.time.Clock;
import java.time.ZoneId;
import javax.sql.DataSource;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods = false)
public class KnowledgeConfig {
    @Bean
    Clock restaurantClock() {
        return Clock.system(ZoneId.of("Asia/Shanghai"));
    }

    @Bean(defaultCandidate = false)
    @Qualifier("vector")
    @ConfigurationProperties("app.datasource.vector")
    DataSourceProperties vectorProperties() {
        return new DataSourceProperties();
    }

    @Bean(defaultCandidate = false)
    @Qualifier("vector")
    @ConfigurationProperties("app.datasource.vector.hikari")
    HikariDataSource vectorDataSource(@Qualifier("vector") DataSourceProperties properties) {
        return properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
    }

    @Bean
    @Lazy
    VectorStore restaurantVectors(@Qualifier("vector") DataSource dataSource, EmbeddingModel model,
            @Value("${spring.ai.openai.embedding.dimensions}") int dimensions) {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.setQueryTimeout(10);
        return PgVectorStore.builder(jdbc, model).initializeSchema(true)
                .vectorTableName("restaurant_vectors").dimensions(dimensions)
                .distanceType(PgVectorStore.PgDistanceType.COSINE_DISTANCE)
                .indexType(PgVectorStore.PgIndexType.NONE).maxDocumentBatchSize(8).build();
    }
}
