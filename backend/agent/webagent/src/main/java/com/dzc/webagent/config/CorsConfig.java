package com.dzc.webagent.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.util.Arrays;
import java.util.List;

/**
 * 跨域：前端独立部署（Vite dev server 或静态托管），与后端不同源，浏览器对 /api/** 的请求都带 Origin。
 * 放在 Servlet Filter 层而不是 {@code WebMvcConfigurer#addCorsMappings}：MVC 处理预检时仍会走映射到的拦截器，
 * 而 SaInterceptor 的登录校验不放过 OPTIONS（预检不带 Cookie），会被打成 401；CorsFilter 在拦截器之前应答预检。
 * 允许的来源见 application.yml 的 webagent.cors.allowed-origins。
 */
@Configuration
public class CorsConfig {

    /** 默认放行的来源：本机 Vite dev server（localhost 与 127.0.0.1 是两个不同的来源，都要列） */
    private static final List<String> DEFAULT_ORIGINS = List.of("http://localhost:5173", "http://127.0.0.1:5173");

    @Bean
    public CorsFilter corsFilter(@Value("${webagent.cors.allowed-origins}") String allowedOrigins) {
        // 与 OPENAI_MODEL 等可选键同口径：.env 里留空视为未配置，用默认值
        List<String> origins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();

        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(origins.isEmpty() ? DEFAULT_ORIGINS : origins);
        // 登录态是 HttpOnly Cookie，跨域携带必须显式允许；允许携带时来源不能写 "*"
        config.setAllowCredentials(true);
        config.setAllowedMethods(List.of("GET", "POST", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Content-Type", "Accept", "webagent-token"));
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return new CorsFilter(source);
    }
}
