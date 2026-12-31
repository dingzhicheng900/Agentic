-- webagent 与 meetingroom 表结构（业务数据；AgentScope 的对话状态由其自身持久化，不入库）。
-- PostgreSQL 上 SQL init 每次启动都跑（spring.sql.init.mode=always），建表与索引全部用 IF NOT EXISTS。
-- 约定：主键统一为应用生成的 uuid 字符串（TEXT）；时间戳统一为毫秒 Long（BIGINT），
--       由 Java 写入 System.currentTimeMillis()，DEFAULT（秒级 ×1000）仅兜底；
--       中文注释以行内 -- 写在每列旁（schema.sql 与实体 @Column(comment) 双份同步维护）。

CREATE TABLE IF NOT EXISTS users (
    -- 主键：应用生成的 uuid，同时是 Sa-Token 的 loginId 与 AgentScope 的 userId
    id            TEXT PRIMARY KEY,
    username      TEXT NOT NULL UNIQUE,             -- 用户名（登录凭据，2-32 字符）
    password_hash TEXT NOT NULL,                    -- BCrypt 密码哈希，永不回传前端
    created_at    BIGINT NOT NULL DEFAULT (CAST(FLOOR(EXTRACT(EPOCH FROM CURRENT_TIMESTAMP)) AS BIGINT) * 1000)  -- 注册时间，毫秒时间戳
);

CREATE TABLE IF NOT EXISTS sessions (
    -- 主键：应用生成的 uuid，与 AgentScope 的 sessionId 同值
    id         TEXT PRIMARY KEY,
    user_id    TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,  -- 归属用户，指向 users.id
    title      TEXT NOT NULL,                        -- 会话标题，默认「新会话」，首条发言后取内容截断
    created_at BIGINT NOT NULL DEFAULT (CAST(FLOOR(EXTRACT(EPOCH FROM CURRENT_TIMESTAMP)) AS BIGINT) * 1000),  -- 创建时间，毫秒时间戳
    updated_at BIGINT NOT NULL DEFAULT (CAST(FLOOR(EXTRACT(EPOCH FROM CURRENT_TIMESTAMP)) AS BIGINT) * 1000)   -- 最近活跃时间，会话列表按它倒序
);

CREATE TABLE IF NOT EXISTS messages (
    -- 主键：应用生成的 uuid（uuid 无时序，排序一律按 created_at）
    id         TEXT PRIMARY KEY,
    session_id TEXT NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,  -- 所属会话，指向 sessions.id
    role       TEXT NOT NULL,                        -- 消息角色：user | assistant
    content    TEXT NOT NULL,                        -- 消息正文
    kind       TEXT,                                 -- 消息类型标记：user_action 用户操作消息（界面卡片动作）；NULL 普通消息（老数据）
    thinking   TEXT,                                 -- 思考过程全文（模型返回 reasoning 时才有），可为空
    a2ui       TEXT,                                 -- A2UI 数据：assistant 行为本轮画面记录 JSON 数组（[{toolCallId,toolName,surfaceId,operations}]），user_action 行为动作对象 JSON，其余为空
    status               TEXT,  -- 本轮结束状态：completed 完成 | stopped 被中断 | error 出错；NULL 视为 completed（老数据）
    thinking_started_at  BIGINT,  -- 思考开始时间，毫秒（首个思考增量到达时刻），供回放显示思考耗时
    thinking_ended_at    BIGINT,  -- 思考结束时间，毫秒；思考中被中断时为空
    created_at BIGINT NOT NULL DEFAULT (CAST(FLOOR(EXTRACT(EPOCH FROM CURRENT_TIMESTAMP)) AS BIGINT) * 1000)   -- 落库时间，毫秒时间戳，历史消息按它升序
);

-- 本轮的工具调用过程（MCP / skill / 内置 / a2ui 一视同仁）：一消息多工具，展示层协议一等结构。
-- 对话上下文照旧由 AgentScope 自管，这张表只服务历史回放展示。
CREATE TABLE IF NOT EXISTS tool_calls (
    -- 主键：应用生成的 uuid
    id           TEXT PRIMARY KEY,
    message_id   TEXT NOT NULL REFERENCES messages(id) ON DELETE CASCADE,  -- 所属 assistant 消息，指向 messages.id
    tool_call_id TEXT NOT NULL,      -- AG-UI 协议 toolCallId（a2ui 画面按它关联 surfaceId）
    tool_name    TEXT NOT NULL,      -- 原始工具名（内置 / MCP / skill / a2ui 一视同仁）
    arguments    TEXT,               -- 参数 JSON 原文（TOOL_CALL_ARGS 增量拼接），未收齐即被中断时为半截
    result       TEXT,               -- 结果文本（TOOL_CALL_RESULT.content；被中断无结果时为空）
    started_at   BIGINT,             -- TOOL_CALL_START 时刻，毫秒（供耗时显示）
    ended_at     BIGINT,             -- TOOL_CALL_END 时刻，毫秒；未 End 即被中断时为空
    seq          INTEGER NOT NULL    -- 同一消息内的启动顺序（毫秒时间戳会撞，按启动序）
);

-- 一轮回复的有序块序列：思考 / 正文 / 工具调用按出现顺序记录。一轮回复在界面上是「多条助手消息 × 有序部件」
-- （思考、一句话、工具、再思考……交替出现），content / thinking / tool_calls 平铺存不下先后与分界，
-- 刷新后靠这张表按与实时一致的规则还原。没有块记录的老数据回放成拍平形态。
-- 对话上下文照旧由 AgentScope 自管，这张表只服务历史回放展示。
CREATE TABLE IF NOT EXISTS message_blocks (
    -- 主键：应用生成的 uuid
    id            TEXT PRIMARY KEY,
    message_id    TEXT NOT NULL REFERENCES messages(id) ON DELETE CASCADE,  -- 所属 assistant 消息，指向 messages.id
    seq           INTEGER NOT NULL,     -- 本轮内的出现顺序（思考 / 正文 / 工具调用统一编号），仅排序用
    kind          TEXT NOT NULL,        -- 块类型：reasoning 思考 | text 正文 | tool 工具调用
    text          TEXT,                 -- 思考 / 正文全文；tool 为空
    started_at    BIGINT,               -- 思考开始时间，毫秒（首个思考增量到达时刻）；其余为空
    ended_at      BIGINT,               -- 思考结束时间，毫秒；思考中被中断时为空
    tool_call_id  TEXT                  -- kind=tool 时指向 tool_calls.tool_call_id（参数 / 结果 / 起止在那边），其余为空
);

-- 字段注释与实体 @Column(comment) 同步；COMMENT ON COLUMN 幂等，每次启动执行。
COMMENT ON COLUMN users.id IS '主键：应用生成的 uuid（Sa-Token loginId / AgentScope userId 同值）';
COMMENT ON COLUMN users.username IS '用户名，唯一，登录凭据之一（2-32 字符）';
COMMENT ON COLUMN users.password_hash IS 'BCrypt 密码哈希，永不回传给前端';
COMMENT ON COLUMN users.created_at IS '注册时间，毫秒时间戳';

COMMENT ON COLUMN sessions.id IS '主键：应用生成的 uuid，与 AgentScope 的 sessionId 同值';
COMMENT ON COLUMN sessions.user_id IS '归属用户，指向 users.id（归属校验用它）';
COMMENT ON COLUMN sessions.title IS '会话标题，默认「新会话」，首条发言后取内容截断';
COMMENT ON COLUMN sessions.created_at IS '创建时间，毫秒时间戳';
COMMENT ON COLUMN sessions.updated_at IS '最近活跃时间，毫秒时间戳，会话列表按它倒序';

COMMENT ON COLUMN messages.id IS '主键：应用生成的 uuid，无时序，排序按 createdAt';
COMMENT ON COLUMN messages.session_id IS '所属会话，指向 sessions.id';
COMMENT ON COLUMN messages.role IS '消息角色：user | assistant';
COMMENT ON COLUMN messages.content IS '消息正文';
COMMENT ON COLUMN messages.kind IS '消息类型标记：user_action 用户操作消息（界面卡片动作）；NULL 普通消息（老数据）';
COMMENT ON COLUMN messages.thinking IS '思考过程全文（模型返回 reasoning 时才有），可为空';
COMMENT ON COLUMN messages.a2ui IS 'A2UI 数据：assistant 行为本轮画面记录 JSON 数组（[{toolCallId,toolName,surfaceId,operations}]），user_action 行为动作对象 JSON，其余为空';
COMMENT ON COLUMN messages.status IS '本轮结束状态：completed 完成 | stopped 被中断 | error 出错；NULL 视为 completed（老数据）';
COMMENT ON COLUMN messages.thinking_started_at IS '思考开始时间，毫秒（首个思考增量到达时刻），供回放显示思考耗时';
COMMENT ON COLUMN messages.thinking_ended_at IS '思考结束时间，毫秒；思考中被中断时为空';
COMMENT ON COLUMN messages.created_at IS '落库时间，毫秒时间戳，历史消息按它升序';

COMMENT ON COLUMN tool_calls.id IS '主键：应用生成的 uuid';
COMMENT ON COLUMN tool_calls.message_id IS '所属 assistant 消息，指向 messages.id';
COMMENT ON COLUMN tool_calls.tool_call_id IS 'AG-UI 协议 toolCallId（a2ui 画面按它关联 surfaceId）';
COMMENT ON COLUMN tool_calls.tool_name IS '原始工具名（内置 / MCP / skill / a2ui 一视同仁）';
COMMENT ON COLUMN tool_calls.arguments IS '参数 JSON 原文（TOOL_CALL_ARGS 增量拼接），未收齐即被中断时为半截';
COMMENT ON COLUMN tool_calls.result IS '结果文本（TOOL_CALL_RESULT.content；被中断无结果时为空）';
COMMENT ON COLUMN tool_calls.started_at IS 'TOOL_CALL_START 时刻，毫秒（供耗时显示）';
COMMENT ON COLUMN tool_calls.ended_at IS 'TOOL_CALL_END 时刻，毫秒；未 End 即被中断时为空';
COMMENT ON COLUMN tool_calls.seq IS '同一消息内的启动顺序（毫秒时间戳会撞，按启动序），仅排序用，不外露';

COMMENT ON COLUMN message_blocks.id IS '主键：应用生成的 uuid';
COMMENT ON COLUMN message_blocks.message_id IS '所属 assistant 消息，指向 messages.id';
COMMENT ON COLUMN message_blocks.seq IS '本轮内的出现顺序（思考 / 正文 / 工具调用统一编号），仅排序用，不外露';
COMMENT ON COLUMN message_blocks.kind IS '块类型：reasoning 思考 | text 正文 | tool 工具调用';
COMMENT ON COLUMN message_blocks.text IS '思考 / 正文全文；tool 为空';
COMMENT ON COLUMN message_blocks.started_at IS '思考开始时间，毫秒（首个思考增量到达时刻）；其余为空';
COMMENT ON COLUMN message_blocks.ended_at IS '思考结束时间，毫秒；思考中被中断时为空';
COMMENT ON COLUMN message_blocks.tool_call_id IS 'kind=tool 时指向 tool_calls.tool_call_id（参数 / 结果 / 起止在那边），其余为空';

-- 会话列表查询：按用户取最近活跃的会话
CREATE INDEX IF NOT EXISTS idx_sessions_user ON sessions(user_id, updated_at DESC);
-- 历史消息查询：按会话取全部消息
CREATE INDEX IF NOT EXISTS idx_messages_session ON messages(session_id, created_at);
-- 工具调用查询：历史回放按消息取该轮全部工具调用，按启动序排列
CREATE INDEX IF NOT EXISTS idx_tool_calls_message ON tool_calls(message_id, seq);
-- 消息块查询：历史回放按消息取该轮的有序块序列
CREATE INDEX IF NOT EXISTS idx_message_blocks_message ON message_blocks(message_id, seq);

-- ===== meetingroom 模块（会议室子 agent）表：由 meetingroom 的 MyBatisMeetingRoomRepository 读写 =====
CREATE TABLE IF NOT EXISTS meeting_rooms (
    id          TEXT PRIMARY KEY,                       -- 会议室 id，如 room-302
    room_number TEXT NOT NULL UNIQUE,                   -- 会议室编号，如 302
    capacity    INTEGER NOT NULL CHECK (capacity > 0),  -- 会议室可容纳人数
    active      BOOLEAN NOT NULL DEFAULT TRUE           -- 是否启用；false 不可查询和预订
);

CREATE TABLE IF NOT EXISTS meeting_room_bookings (
    id           TEXT PRIMARY KEY,                      -- 预订 id，应用生成 uuid
    user_id      TEXT NOT NULL,                         -- 预订所属用户 id（不建外键到 users，保持 meetingroom 独立）
    room_id      TEXT NOT NULL REFERENCES meeting_rooms(id),  -- 会议室 id
    booking_date DATE NOT NULL,                         -- 预订日期
    start_time   TIME NOT NULL,                         -- 开始时间
    end_time     TIME NOT NULL,                         -- 结束时间（半开区间，不含）
    attendees    INTEGER NOT NULL CHECK (attendees > 0),  -- 参会人数
    status       TEXT NOT NULL CHECK (status IN ('ACTIVE', 'CANCELED')),  -- 预订状态
    operation_id TEXT,                                  -- 本次业务操作 id，仅审计，可空
    created_at   BIGINT NOT NULL,                       -- 创建时间，毫秒时间戳（UTC）
    updated_at   BIGINT NOT NULL,                       -- 最后更新时间，毫秒时间戳（UTC）
    CHECK (end_time > start_time)
);

-- 首次启动播种 5 个演示房间；重复启动不覆盖已有数据
INSERT INTO meeting_rooms (id, room_number, capacity, active) VALUES
    ('room-101', '101', 4, TRUE),
    ('room-201', '201', 6, TRUE),
    ('room-202', '202', 8, TRUE),
    ('room-302', '302', 8, TRUE),
    ('room-501', '501', 12, TRUE)
ON CONFLICT (id) DO NOTHING;

COMMENT ON COLUMN meeting_rooms.id IS '会议室 id，如 room-302';
COMMENT ON COLUMN meeting_rooms.room_number IS '会议室编号，如 302，唯一';
COMMENT ON COLUMN meeting_rooms.capacity IS '会议室可容纳人数';
COMMENT ON COLUMN meeting_rooms.active IS '是否启用；false 不可查询和预订';

COMMENT ON COLUMN meeting_room_bookings.id IS '预订 id，应用生成 uuid';
COMMENT ON COLUMN meeting_room_bookings.user_id IS '预订所属用户 id（归属校验 ensureOwner 用；不建外键到 users）';
COMMENT ON COLUMN meeting_room_bookings.room_id IS '会议室 id，指向 meeting_rooms.id';
COMMENT ON COLUMN meeting_room_bookings.booking_date IS '预订日期';
COMMENT ON COLUMN meeting_room_bookings.start_time IS '开始时间';
COMMENT ON COLUMN meeting_room_bookings.end_time IS '结束时间（半开区间，不含）';
COMMENT ON COLUMN meeting_room_bookings.attendees IS '参会人数';
COMMENT ON COLUMN meeting_room_bookings.status IS '预订状态：ACTIVE 有效 | CANCELED 已取消';
COMMENT ON COLUMN meeting_room_bookings.operation_id IS '本次业务操作 id，仅用于审计，可空';
COMMENT ON COLUMN meeting_room_bookings.created_at IS '创建时间，毫秒时间戳（UTC）';
COMMENT ON COLUMN meeting_room_bookings.updated_at IS '最后更新时间，毫秒时间戳（UTC）';

-- 冲突判断：按房间 + 日期查有效预订
CREATE INDEX IF NOT EXISTS idx_meeting_room_bookings_room_date
    ON meeting_room_bookings(room_id, booking_date, status);
-- 按用户查自己的预订（幂等查重也按 userId 过滤）
CREATE INDEX IF NOT EXISTS idx_meeting_room_bookings_user
    ON meeting_room_bookings(user_id);
-- 审计操作 id 在同一用户下唯一（等价于原 JSON 文件加载时的校验）
CREATE UNIQUE INDEX IF NOT EXISTS uk_meeting_room_bookings_operation
    ON meeting_room_bookings(user_id, operation_id) WHERE operation_id IS NOT NULL;
