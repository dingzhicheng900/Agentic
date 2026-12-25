package com.dzc.webagent.chat;

import com.dzc.webagent.auth.CurrentUser;
import com.dzc.webagent.config.OpenApiConfig;
import com.dzc.webagent.model.MessageView;
import com.dzc.webagent.model.RenameRequest;
import com.dzc.webagent.model.SessionView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 会话 CRUD 与历史；归属校验统一在 SessionService.owned()。 */
@Tag(name = "会话管理", description = """
        当前登录用户的会话增删改查与展示历史。
        路径里的 `{id}` 是会话 uuid，所有接口都先做归属校验：不存在与不属于本人统一返回 404，不泄露会话是否存在。""")
@SecurityRequirement(name = OpenApiConfig.TOKEN_SCHEME)
@RestController
@RequestMapping("/api/sessions")
@RequiredArgsConstructor
public class SessionController {

    private final SessionService sessionService;

    @Operation(summary = "会话列表")
    @GetMapping
    public List<SessionView> list() {
        return sessionService.listByUser(CurrentUser.id()).stream()
                .map(SessionView::of)
                .toList();
    }

    @Operation(summary = "新建会话")
    @PostMapping
    public SessionView create(@RequestBody(required = false) RenameRequest req) {
        String title = req == null ? null : req.title();
        return SessionView.of(sessionService.create(CurrentUser.id(), title));
    }

    @Operation(summary = "会话改名")
    @PatchMapping("/{id}")
    public void rename(@PathVariable String id, @Valid @RequestBody RenameRequest req) {
        sessionService.rename(CurrentUser.id(), id, req.title());
    }

    @Operation(summary = "删除会话")
    @DeleteMapping("/{id}")
    public void delete(@PathVariable String id) {
        sessionService.delete(CurrentUser.id(), id);
    }

    @Operation(summary = "会话历史消息")
    @GetMapping("/{id}/messages")
    public List<MessageView> messages(@PathVariable String id) {
        return sessionService.history(CurrentUser.id(), id);
    }
}
