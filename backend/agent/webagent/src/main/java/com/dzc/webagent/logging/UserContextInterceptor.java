package com.dzc.webagent.logging;

import cn.dev33.satoken.stp.StpUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 登录用户进 MDC：登录态有效时把 userId 放进 MDC（键 userId）与请求属性，
 * 请求线程的日志行即 [traceId,userId]（application.yml 的 logging.pattern.level）。
 * 不用过滤器做这件事：Sa-Token 的上下文是 ThreadLocal、由它自带的上下文过滤器初始化，
 * 在过滤器里调 StpUtil 会依赖两个过滤器的相对顺序；拦截器阶段（SaInterceptor 已能正常工作）没有这个问题。
 * 注册在 SaInterceptor 之后、拦 /api/**（见 config/SaTokenConfig）。
 */
public class UserContextInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                             @NonNull Object handler) {
        if (StpUtil.isLogin()) {
            String userId = StpUtil.getLoginIdAsString();
            MDC.put(RequestLogFilter.USER_ID_KEY, userId);
            request.setAttribute(RequestLogFilter.USER_ID_ATTRIBUTE, userId);
        }
        return true;
    }

    @Override
    public void afterCompletion(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                @NonNull Object handler, @Nullable Exception ex) {
        // traceId 由 RequestLogFilter 的 finally 统一清；这里只清自己放的 userId
        MDC.remove(RequestLogFilter.USER_ID_KEY);
    }
}
