package com.dzc.webagent.auth;

import cn.dev33.satoken.stp.StpUtil;
import com.dzc.webagent.entity.User;
import com.dzc.webagent.exception.BizException;
import com.dzc.webagent.exception.ErrorCode;
import com.dzc.webagent.mapper.UserMapper;
import com.mybatisflex.core.query.QueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import static com.dzc.webagent.entity.table.UserTableDef.USER;

/**
 * 注册/登录/当前用户。会话由 Sa-Token 管理（JWT Simple 模式）：
 * login() 调 StpUtil.login 后，token 自动写入 HttpOnly Cookie。
 * 用户主键为 uuid 字符串，同时充当 AgentScope 的 userId。
 * 入参格式由请求 record 上的 Bean Validation 负责，这里只有业务规则。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    // 用户表查询
    private final UserMapper userMapper;
    // 密码哈希与校验（BCrypt）
    private final PasswordEncoder passwordEncoder;

    public User register(String username, String rawPassword) {
        if (userMapper.existsByUsername(username)) {
            throw new BizException(ErrorCode.USERNAME_TAKEN);
        }
        User user = User.registered(username, passwordEncoder.encode(rawPassword));
        userMapper.insertSelective(user);
        log.info("新用户注册：id={} username={}", user.getId(), username);
        return user;
    }

    public User login(String username, String rawPassword) {
        User user = userMapper.selectOneByQuery(QueryWrapper.create().where(USER.USERNAME.eq(username)));
        if (user == null || !passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            throw new BizException(ErrorCode.INVALID_CREDENTIALS);
        }
        StpUtil.login(user.getId());
        log.info("用户登录：id={} username={}", user.getId(), username);
        return user;
    }

    public User currentUser() {
        String userId = StpUtil.getLoginIdAsString();
        User user = userMapper.selectOneById(userId);
        if (user == null) {
            StpUtil.logout(); // token 有效但用户已被删，顺手清掉会话
            throw new BizException(ErrorCode.UNAUTHORIZED, "用户不存在");
        }
        return user;
    }
}
