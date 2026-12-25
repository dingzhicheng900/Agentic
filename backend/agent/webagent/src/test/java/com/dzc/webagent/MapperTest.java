package com.dzc.webagent;

import com.dzc.webagent.entity.ChatSession;
import com.dzc.webagent.entity.Message;
import com.dzc.webagent.entity.enums.MessageRole;
import com.dzc.webagent.entity.User;
import com.dzc.webagent.mapper.ChatSessionMapper;
import com.dzc.webagent.mapper.MessageMapper;
import com.dzc.webagent.mapper.UserMapper;
import com.dzc.webagent.support.BaseIntegrationTest;
import com.mybatisflex.core.query.QueryWrapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.UUID;

import static com.dzc.webagent.entity.table.MessageTableDef.MESSAGE;
import static org.assertj.core.api.Assertions.assertThat;

/** 三个 Mapper 跑真实 PostgreSQL 测试 schema：CRUD、排序、级联删除。 */
class MapperTest extends BaseIntegrationTest {

    @Autowired UserMapper userMapper;
    @Autowired ChatSessionMapper sessionMapper;
    @Autowired MessageMapper messageMapper;

    private User newUser(String name) {
        User user = new User();
        user.setId(UUID.randomUUID().toString());
        user.setUsername(name);
        user.setPasswordHash("hash-" + name);
        userMapper.insertSelective(user); // createdAt 留空走 DB 默认值，验证兜底
        return user;
    }

    private ChatSession newSession(User user) {
        ChatSession session = new ChatSession();
        session.setId(UUID.randomUUID().toString());
        session.setUserId(user.getId());
        session.setTitle("新会话");
        sessionMapper.insertSelective(session);
        return session;
    }

    private void addMessage(String sessionId, MessageRole role, String content, Long createdAt) {
        Message m = new Message();
        m.setId(UUID.randomUUID().toString());
        m.setSessionId(sessionId);
        m.setRole(role);
        m.setContent(content);
        m.setCreatedAt(createdAt);
        messageMapper.insertSelective(m);
    }

    @Test
    void userInsertAndQuery() {
        User user = newUser("mapper_u1");
        assertThat(user.getId()).isNotBlank();

        User loaded = userMapper.selectOneById(user.getId());
        assertThat(loaded.getUsername()).isEqualTo("mapper_u1");
        assertThat(loaded.getCreatedAt()).isPositive(); // DB 默认值兜底生效

        User byName = userMapper.selectOneByQuery(
                QueryWrapper.create().where(com.dzc.webagent.entity.table.UserTableDef.USER.USERNAME.eq("mapper_u1")));
        assertThat(byName.getId()).isEqualTo(user.getId());
    }

    @Test
    void sessionListOrderedByUpdatedAtDesc() {
        User user = newUser("mapper_u2");
        ChatSession older = newSession(user);
        ChatSession newer = newSession(user);
        // 手动制造更新时间差：老会话定在 2000-01-01，新会话用当前毫秒
        older.setUpdatedAt(946684800000L);
        sessionMapper.update(older);

        List<ChatSession> list = sessionMapper.listByUserIdOrderByUpdatedAtDesc(user.getId());
        assertThat(list).extracting(ChatSession::getId).containsExactly(newer.getId(), older.getId());
        assertThat(sessionMapper.selectByUserIdAndId(user.getId(), older.getId()).getId()).isEqualTo(older.getId());
        assertThat(sessionMapper.selectByUserIdAndId("other-user", older.getId())).isNull();
    }

    @Test
    void messagesOrderedByCreatedAtAndDeletableBySession() {
        User user = newUser("mapper_u3");
        ChatSession session = newSession(user);
        // id 是 uuid 无时序，排序依据 createdAt（毫秒时间戳）
        addMessage(session.getId(), MessageRole.USER, "问题", 1762467153481L);
        addMessage(session.getId(), MessageRole.ASSISTANT, "回答", 1762467153482L);
        addMessage(session.getId(), MessageRole.USER, "追问", 1762467153483L);

        List<Message> history = messageMapper.selectListByQuery(QueryWrapper.create()
                .where(MESSAGE.SESSION_ID.eq(session.getId()))
                .orderBy(MESSAGE.CREATED_AT.asc(), MESSAGE.ID.asc()));
        assertThat(history).extracting(Message::getRole)
                .containsExactly(MessageRole.USER, MessageRole.ASSISTANT, MessageRole.USER);

        messageMapper.deleteByQuery(QueryWrapper.create().where(MESSAGE.SESSION_ID.eq(session.getId())));
        assertThat(messageMapper.selectCountByQuery(
                QueryWrapper.create().where(MESSAGE.SESSION_ID.eq(session.getId())))).isZero();
    }
}
