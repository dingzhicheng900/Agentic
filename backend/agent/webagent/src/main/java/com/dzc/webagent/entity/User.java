package com.dzc.webagent.entity;

import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.Table;
import lombok.Data;

import java.util.UUID;

/**
 * 用户表实体。id 是应用生成的 uuid，同时充当 Sa-Token 的 loginId 与 AgentScope 的 userId。
 * 新建一行走 registered()：id 与注册时间（毫秒 Long）在那里生成；schema.sql 的 DEFAULT 仅作兜底。
 */
@Data
@Table("users")
public class User {

    @Id
    @Column(comment = "主键：应用生成的 uuid（Sa-Token loginId / AgentScope userId 同值）")
    private String id;

    @Column(comment = "用户名，唯一，登录凭据之一（2-32 字符）")
    private String username;

    @Column(comment = "BCrypt 密码哈希，永不回传给前端")
    private String passwordHash;

    @Column(comment = "注册时间，毫秒时间戳")
    private Long createdAt;

    /** 新注册的用户：id 与注册时间在此生成，调用方只传用户名与密码哈希 */
    public static User registered(String username, String passwordHash) {
        User user = new User();
        user.id = UUID.randomUUID().toString();
        user.username = username;
        user.passwordHash = passwordHash;
        user.createdAt = System.currentTimeMillis();
        return user;
    }
}
