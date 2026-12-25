package com.dzc.webagent.auth;

import cn.dev33.satoken.stp.StpUtil;
import com.dzc.webagent.config.OpenApiConfig;
import com.dzc.webagent.entity.User;
import com.dzc.webagent.model.LoginRequest;
import com.dzc.webagent.model.RegisterRequest;
import com.dzc.webagent.model.UserView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 注册/登录/登出/me；Cookie 由 Sa-Token 在 login 时自动写入（HttpOnly + SameSite=Lax）。 */
@Tag(name = "认证", description = """
        注册、登录、登出、查当前用户。注册即登录。
        token 只出现在登录/注册响应的 Set-Cookie 里（响应体不含 token）。""")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @Operation(summary = "注册（注册即登录）")
    @PostMapping("/register")
    public UserView register(@Valid @RequestBody RegisterRequest req) {
        User user = authService.register(req.username(), req.password());
        StpUtil.login(user.getId()); // 注册即登录，前端拿到 Cookie 直接进主界面
        return UserView.of(user);
    }

    @Operation(summary = "登录")
    @PostMapping("/login")
    public UserView login(@Valid @RequestBody LoginRequest req) {
        return UserView.of(authService.login(req.username(), req.password()));
    }

    @Operation(summary = "登出")
    @SecurityRequirement(name = OpenApiConfig.TOKEN_SCHEME)
    @PostMapping("/logout")
    public void logout() {
        StpUtil.logout();
    }

    @Operation(summary = "当前登录用户")
    @SecurityRequirement(name = OpenApiConfig.TOKEN_SCHEME)
    @GetMapping("/me")
    public UserView me() {
        return UserView.of(authService.currentUser());
    }
}
