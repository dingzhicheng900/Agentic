package com.dzc.webagent.chat;

import com.dzc.webagent.config.MeetingRoomAssistant;
import com.dzc.webagent.entity.ChatSession;
import com.dzc.webagent.entity.Message;
import com.dzc.webagent.entity.MessageBlock;
import com.dzc.webagent.entity.enums.MessageRole;
import com.dzc.webagent.entity.enums.MessageStatus;
import com.dzc.webagent.entity.ToolCall;
import com.dzc.webagent.exception.BizException;
import com.dzc.webagent.exception.ErrorCode;
import com.dzc.webagent.mapper.ChatSessionMapper;
import com.dzc.webagent.mapper.MessageBlockMapper;
import com.dzc.webagent.mapper.MessageMapper;
import com.dzc.webagent.mapper.ToolCallMapper;
import com.dzc.webagent.model.MessageView;
import io.agentscope.harness.agent.HarnessAgent;
import com.mybatisflex.core.query.QueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.dzc.webagent.entity.table.MessageBlockTableDef.MESSAGE_BLOCK;
import static com.dzc.webagent.entity.table.MessageTableDef.MESSAGE;
import static com.dzc.webagent.entity.table.ToolCallTableDef.TOOL_CALL;

/**
 * 会话 web 层操作：列表/归属校验/改名/删除/展示历史/消息落库。
 * 对话上下文属于 AgentScope：删除会话时用 clearContext 同步清理，恢复与压缩不在这里管。
 * 主键统一为 uuid 字符串；时间戳由本服务以毫秒 Long 写入（uuid 无时序，消息排序靠 createdAt）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SessionService {

    /** 新建会话的占位标题，首次发言后会替换成内容截断 */
    private static final String DEFAULT_TITLE = "新会话";

    private final ChatSessionMapper sessionMapper;
    private final MessageMapper messageMapper;
    private final ToolCallMapper toolCallMapper;
    private final MessageBlockMapper messageBlockMapper;
    private final HarnessAgent agent;
    private final MeetingRoomAssistant meetingRoomAssistant;

    public ChatSession create(String userId, String title) {
        ChatSession session = new ChatSession();
        session.setId(UUID.randomUUID().toString());
        session.setUserId(userId);
        session.setTitle(defaultTitle(title));
        session.setCreatedAt(now());
        session.setUpdatedAt(now());
        sessionMapper.insertSelective(session);
        return session;
    }

    /** 新建会话标题：先去首尾空白，空或纯空白回落默认标题 */
    private static String defaultTitle(String title) {
        return StringUtils.defaultIfBlank(StringUtils.trim(title), DEFAULT_TITLE);
    }

    public List<ChatSession> listByUser(String userId) {
        return sessionMapper.listByUserIdOrderByUpdatedAtDesc(userId);
    }

    /** 归属校验：不存在与不属于本人统一报 404，不向外泄露会话存在性 */
    public ChatSession owned(String userId, String sessionId) {
        ChatSession session = sessionMapper.selectByUserIdAndId(userId, sessionId);
        if (session == null) {
            throw new BizException(ErrorCode.SESSION_NOT_FOUND);
        }
        return session;
    }

    public void rename(String userId, String sessionId, String newTitle) {
        ChatSession session = owned(userId, sessionId);
        session.setTitle(newTitle.trim());
        session.setUpdatedAt(now());
        sessionMapper.update(session);
    }

    /** 删除 web 层数据，并尽力清理 AgentScope 侧按 (userId, sessionId) 存的会话状态 */
    public void delete(String userId, String sessionId) {
        owned(userId, sessionId);
        messageMapper.deleteByQuery(QueryWrapper.create().where(MESSAGE.SESSION_ID.eq(sessionId)));
        sessionMapper.deleteById(sessionId);
        try {
            agent.clearContext(userId, sessionId);
        } catch (Exception e) {
            log.warn("清理 AgentScope 会话状态失败（不影响 web 层删除）：{}", e.getMessage());
        }
        try {
            meetingRoomAssistant.clearContext(userId, sessionId);
        } catch (Exception e) {
            log.warn("清理会议室子会话失败（不影响 web 层删除）：{}", e.getMessage());
        }
    }

    /** 展示历史：messages 按落库时间升序，每条 assistant 消息附上该轮工具调用（按启动序）与块序列（按出现顺序） */
    public List<MessageView> history(String userId, String sessionId) {
        owned(userId, sessionId);
        // id 是 uuid 无时序，按落库时间排序，id 仅作同毫秒兜底
        List<Message> messages = messageMapper.selectListByQuery(QueryWrapper.create()
                .where(MESSAGE.SESSION_ID.eq(sessionId))
                .orderBy(MESSAGE.CREATED_AT.asc(), MESSAGE.ID.asc()));
        if (messages.isEmpty()) {
            return List.of();
        }
        // 该会话全部工具调用，按消息分组、组内按启动序；user 消息本来就没有
        List<String> messageIds = messages.stream().map(Message::getId).toList();
        Map<String, List<ToolCall>> callsByMessage = new HashMap<>();
        for (ToolCall call : toolCallMapper.selectListByQuery(QueryWrapper.create()
                .where(TOOL_CALL.MESSAGE_ID.in(messageIds))
                .orderBy(TOOL_CALL.MESSAGE_ID.asc(), TOOL_CALL.SEQ.asc()))) {
            callsByMessage.computeIfAbsent(call.getMessageId(), id -> new ArrayList<>()).add(call);
        }
        // 该会话全部消息块，按消息分组、组内按出现顺序
        Map<String, List<MessageBlock>> blocksByMessage = new HashMap<>();
        for (MessageBlock block : messageBlockMapper.selectListByQuery(QueryWrapper.create()
                .where(MESSAGE_BLOCK.MESSAGE_ID.in(messageIds))
                .orderBy(MESSAGE_BLOCK.MESSAGE_ID.asc(), MESSAGE_BLOCK.SEQ.asc()))) {
            blocksByMessage.computeIfAbsent(block.getMessageId(), id -> new ArrayList<>()).add(block);
        }
        return messages.stream()
                .map(message -> MessageView.of(message,
                        callsByMessage.getOrDefault(message.getId(), List.of()),
                        blocksByMessage.getOrDefault(message.getId(), List.of())))
                .toList();
    }

    /** 记录用户发言：首条发言顺带把「新会话」标题改成内容截断，并 touch updated_at */
    public void recordUserTurn(ChatSession session, String content) {
        Message message = new Message();
        message.setId(UUID.randomUUID().toString());
        message.setSessionId(session.getId());
        message.setRole(MessageRole.USER);
        message.setContent(content);
        message.setCreatedAt(now());
        messageMapper.insertSelective(message);
        if (DEFAULT_TITLE.equals(session.getTitle())) {
            session.setTitle(content.length() > 30 ? content.substring(0, 30) + "…" : content);
        }
        session.setUpdatedAt(now());
        sessionMapper.update(session);
    }

    /**
     * 记录用户操作消息（A2UI 界面卡片动作的展示层记录）：只为前端显示与刷新恢复，
     * 不进模型上下文（喂给 agent 的只有注入文本），因此不算发言，不改标题、不 touch updated_at。
     * a2ui 列存动作对象 JSON，前端靠它在刷新后把卡片恢复成已提交（只读 + 回填所选值）。
     */
    public void recordUserAction(ChatSession session, String content, String a2uiActionJson) {
        Message message = new Message();
        message.setId(UUID.randomUUID().toString());
        message.setSessionId(session.getId());
        message.setRole(MessageRole.USER);
        message.setKind(Message.KIND_USER_ACTION);
        message.setContent(content);
        message.setA2ui(a2uiActionJson);
        message.setCreatedAt(now());
        messageMapper.insertSelective(message);
    }

    /**
     * assistant 消息落库（含本轮全部工具调用与块序列，事务保证三张表一起成或一起不成）：
     * 工具调用的 id 与 messageId 在这里回填，seq 用收集器给的启动序；块同理，seq 是出现顺序。
     */
    @Transactional
    public Message insertAssistant(String sessionId, String content, String thinking, String a2ui,
                                   MessageStatus status, Long thinkingStartedAt, Long thinkingEndedAt,
                                   List<ToolCall> toolCalls, List<MessageBlock> blocks) {
        Message message = new Message();
        message.setId(UUID.randomUUID().toString());
        message.setSessionId(sessionId);
        message.setRole(MessageRole.ASSISTANT);
        message.setContent(content);
        message.setThinking(thinking);
        message.setA2ui(a2ui);
        message.setStatus(status);
        message.setThinkingStartedAt(thinkingStartedAt);
        message.setThinkingEndedAt(thinkingEndedAt);
        message.setCreatedAt(now());
        messageMapper.insertSelective(message);
        if (toolCalls != null && !toolCalls.isEmpty()) {
            for (ToolCall call : toolCalls) {
                call.setId(UUID.randomUUID().toString());
                call.setMessageId(message.getId());
                toolCallMapper.insertSelective(call);
            }
        }
        if (blocks != null && !blocks.isEmpty()) {
            for (MessageBlock block : blocks) {
                block.setId(UUID.randomUUID().toString());
                block.setMessageId(message.getId());
                messageBlockMapper.insertSelective(block);
            }
        }
        return message;
    }

    /** Java 写入的时间戳：毫秒 Long，同毫秒内多条消息排序由 id 兜底；schema.sql 的 DEFAULT（秒×1000）仅兜底 */
    public static long now() {
        return System.currentTimeMillis();
    }
}
