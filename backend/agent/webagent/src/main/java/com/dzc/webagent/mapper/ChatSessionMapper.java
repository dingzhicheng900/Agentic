package com.dzc.webagent.mapper;

import com.dzc.webagent.entity.ChatSession;
import com.mybatisflex.core.BaseMapper;
import com.mybatisflex.core.query.QueryWrapper;

import java.util.List;

import static com.dzc.webagent.entity.table.ChatSessionTableDef.CHAT_SESSION;

/** 会话表 CRUD。 */
public interface ChatSessionMapper extends BaseMapper<ChatSession> {

    /** 按会话与归属用户查询，查不到即无访问权。 */
    default ChatSession selectByUserIdAndId(String userId, String sessionId) {
        return selectOneByQuery(QueryWrapper.create()
                .where(CHAT_SESSION.USER_ID.eq(userId))
                .and(CHAT_SESSION.ID.eq(sessionId)));
    }

    /** 按用户取会话列表，最近更新的排前面。 */
    default List<ChatSession> listByUserIdOrderByUpdatedAtDesc(String userId) {
        return selectListByQuery(QueryWrapper.create()
                .where(CHAT_SESSION.USER_ID.eq(userId))
                .orderBy(CHAT_SESSION.UPDATED_AT.desc()));
    }
}
