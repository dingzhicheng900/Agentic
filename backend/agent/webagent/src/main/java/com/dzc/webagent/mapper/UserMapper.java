package com.dzc.webagent.mapper;

import com.dzc.webagent.entity.User;
import com.mybatisflex.core.BaseMapper;
import com.mybatisflex.core.query.QueryWrapper;

import static com.dzc.webagent.entity.table.UserTableDef.USER;

/** 用户表 CRUD；复杂查询用 QueryWrapper（列引用来自编译期生成的 UserTableDef）。 */
public interface UserMapper extends BaseMapper<User> {

    /** 用户名是否已被注册。 */
    default boolean existsByUsername(String username) {
        return selectCountByQuery(QueryWrapper.create().where(USER.USERNAME.eq(username))) > 0;
    }
}
