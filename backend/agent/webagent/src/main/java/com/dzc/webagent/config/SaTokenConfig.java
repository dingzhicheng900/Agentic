package com.dzc.webagent.config;

import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.jwt.StpLogicJwtForSimple;
import cn.dev33.satoken.stp.StpLogic;
import cn.dev33.satoken.stp.StpUtil;
import com.dzc.webagent.logging.UserContextInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Sa-Token 装配：JWT Simple 模式 + 登录校验拦截器 + BCrypt 密码哈希。
 * jwt-secret-key 由 main() 启动时写入系统属性（application.yml 有说明）。
 */
@Configuration
public class SaTokenConfig implements WebMvcConfigurer {

    /**
     * JWT Simple 模式：token 是 JWT 格式，但会话状态仍在服务端内存——
     * 换来登出/过期/踢人的完整能力；代价是重启后需重新登录（application.yml 已注明）。
     */
    @Bean
    public StpLogic stpLogic() {
        return new StpLogicJwtForSimple();
    }

    /** 密码哈希只用 spring-security-crypto 单包，不引入 Security 过滤链 */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * 登录校验：拦 /api/**，放行注册/登录/Actuator 健康检查；静态页不走 /api 前缀，天然放行。
     * UserContextInterceptor 注册在 SaInterceptor 之后（登录态已校验），把 userId 放进 MDC 与请求属性。
     * loggers / metrics 等其余 Actuator 端点不在放行名单里：登录后才能访问。
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SaInterceptor(handler -> StpUtil.checkLogin()))
                .addPathPatterns("/api/**")
                .excludePathPatterns("/api/auth/login", "/api/auth/register", "/api/actuator/health");
        registry.addInterceptor(new UserContextInterceptor())
                .addPathPatterns("/api/**");
    }
}
