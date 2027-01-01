-- expressagent 快递轨迹表结构（业务数据：承运商字典 + 运单主表 + 轨迹节点表）。
-- PostgreSQL 上 SQL init 每次启动都跑（spring.sql.init.mode=always），建表、索引与种子数据全部幂等。
-- 约定：主键统一为应用生成的 uuid 字符串（TEXT）；时间戳统一为毫秒 Long（BIGINT），UTC；
--       中文注释以行内 -- 写在每列旁（schema.sql 与实体 @Column(comment) 双份同步维护）。

CREATE TABLE IF NOT EXISTS express_carriers (
    code   TEXT PRIMARY KEY,                 -- 承运商编码，行业通用小写码，如 sf / yto / jd / zto
    name   TEXT NOT NULL UNIQUE,             -- 承运商名称，如 顺丰速运
    active BOOLEAN NOT NULL DEFAULT TRUE     -- 是否启用；false 停用（历史运单仍可引用）
);

CREATE TABLE IF NOT EXISTS express_waybills (
    id           TEXT PRIMARY KEY,           -- 运单 id，应用生成 uuid
    tracking_no  TEXT NOT NULL UNIQUE,       -- 快递单号，入库前归一化（去空格、转大写）
    carrier_code TEXT NOT NULL REFERENCES express_carriers(code), -- 承运商编码，指向 express_carriers.code
    status_code  TEXT NOT NULL CHECK (status_code IN (
                     'PICKED_UP', 'DEPARTED_FROM_HUB', 'ARRIVED_AT_HUB',
                     'OUT_FOR_DELIVERY', 'DELIVERED', 'EXCEPTION', 'RETURNED_TO_SENDER')),
                                             -- 当前统一状态码（与最新轨迹节点一致）
    created_at   BIGINT NOT NULL,            -- 创建时间，毫秒时间戳（UTC）
    updated_at   BIGINT NOT NULL             -- 最后更新时间，毫秒时间戳（UTC）
);

CREATE TABLE IF NOT EXISTS express_tracking_events (
    id          TEXT PRIMARY KEY,            -- 节点 id，应用生成 uuid
    waybill_id  TEXT NOT NULL REFERENCES express_waybills(id) ON DELETE CASCADE, -- 所属运单，指向 express_waybills.id
    seq         INTEGER NOT NULL CHECK (seq > 0), -- 运单内节点顺序，从 1 开始；按事件时间升序分配
    event_time  BIGINT NOT NULL,             -- 节点发生时间，毫秒时间戳（UTC）
    status_code TEXT NOT NULL CHECK (status_code IN (
                   'PICKED_UP', 'DEPARTED_FROM_HUB', 'ARRIVED_AT_HUB',
                   'OUT_FOR_DELIVERY', 'DELIVERED', 'EXCEPTION', 'RETURNED_TO_SENDER')),
                                             -- 该节点统一状态码
    action      TEXT NOT NULL,               -- 节点动作描述（对外展示文案），如 已签收，签收人：本人
    location    TEXT,                        -- 节点发生地点，如 杭州市西湖区；可为空
    created_at  BIGINT NOT NULL,             -- 入库时间，毫秒时间戳（UTC）
    UNIQUE (waybill_id, seq)                 -- 同运单序号唯一；该索引同时覆盖按运单查轨迹
);

-- 字段注释与实体 @Column(comment) 同步；COMMENT ON COLUMN 幂等，每次启动执行。
COMMENT ON COLUMN express_carriers.code IS '承运商编码，行业通用小写码，如 sf / yto / jd / zto';
COMMENT ON COLUMN express_carriers.name IS '承运商名称，如 顺丰速运';
COMMENT ON COLUMN express_carriers.active IS '是否启用；false 停用（历史运单仍可引用）';

COMMENT ON COLUMN express_waybills.id IS '运单 id，应用生成 uuid';
COMMENT ON COLUMN express_waybills.tracking_no IS '快递单号，入库前归一化（去空格、转大写）';
COMMENT ON COLUMN express_waybills.carrier_code IS '承运商编码，指向 express_carriers.code';
COMMENT ON COLUMN express_waybills.status_code IS '当前统一状态码（与最新轨迹节点一致）';
COMMENT ON COLUMN express_waybills.created_at IS '创建时间，毫秒时间戳（UTC）';
COMMENT ON COLUMN express_waybills.updated_at IS '最后更新时间，毫秒时间戳（UTC）';

COMMENT ON COLUMN express_tracking_events.id IS '节点 id，应用生成 uuid';
COMMENT ON COLUMN express_tracking_events.waybill_id IS '所属运单，指向 express_waybills.id';
COMMENT ON COLUMN express_tracking_events.seq IS '运单内节点顺序，从 1 开始；按事件时间升序分配';
COMMENT ON COLUMN express_tracking_events.event_time IS '节点发生时间，毫秒时间戳（UTC）';
COMMENT ON COLUMN express_tracking_events.status_code IS '该节点统一状态码';
COMMENT ON COLUMN express_tracking_events.action IS '节点动作描述（对外展示文案），如 已签收，签收人：本人';
COMMENT ON COLUMN express_tracking_events.location IS '节点发生地点，如 杭州市西湖区；可为空';
COMMENT ON COLUMN express_tracking_events.created_at IS '入库时间，毫秒时间戳（UTC）';

-- 首次启动播种 4 家承运商与 4 个演示运单；重复启动不覆盖已有数据
INSERT INTO express_carriers (code, name, active) VALUES
    ('sf', '顺丰速运', TRUE),
    ('yto', '圆通速递', TRUE),
    ('jd', '京东物流', TRUE),
    ('zto', '中通快递', TRUE)
ON CONFLICT (code) DO NOTHING;

INSERT INTO express_waybills (id, tracking_no, carrier_code, status_code, created_at, updated_at) VALUES
    ('00000000-0000-4000-8000-000000000001', 'SF1234567890', 'sf', 'DELIVERED', 1797729120000, 1797849840000),
    ('00000000-0000-4000-8000-000000000002', 'YTO9876543210', 'yto', 'OUT_FOR_DELIVERY', 1797822120000, 1797902100000),
    ('00000000-0000-4000-8000-000000000003', 'JD7788990011', 'jd', 'ARRIVED_AT_HUB', 1797892200000, 1797906000000),
    ('00000000-0000-4000-8000-000000000004', 'ZTO5566778899', 'zto', 'PICKED_UP', 1797901500000, 1797901500000)
ON CONFLICT (id) DO NOTHING;

INSERT INTO express_tracking_events (id, waybill_id, seq, event_time, status_code, action, location, created_at) VALUES
    ('11111111-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000001', 1, 1797729120000, 'PICKED_UP', '已揽收', '广东省深圳市南山区', 1797729120000),
    ('11111111-0000-4000-8000-000000000002', '00000000-0000-4000-8000-000000000001', 2, 1797774000000, 'DEPARTED_FROM_HUB', '离开深圳市，发往杭州转运中心', '深圳市转运中心', 1797774000000),
    ('11111111-0000-4000-8000-000000000003', '00000000-0000-4000-8000-000000000001', 3, 1797811500000, 'ARRIVED_AT_HUB', '到达杭州转运中心', '杭州市转运中心', 1797811500000),
    ('11111111-0000-4000-8000-000000000004', '00000000-0000-4000-8000-000000000001', 4, 1797837600000, 'OUT_FOR_DELIVERY', '到达网点，正在派送', '杭州市西湖区文新网点', 1797837600000),
    ('11111111-0000-4000-8000-000000000005', '00000000-0000-4000-8000-000000000001', 5, 1797849840000, 'DELIVERED', '已签收，签收人：本人', '杭州市西湖区', 1797849840000),
    ('22222222-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000002', 1, 1797822120000, 'PICKED_UP', '已揽收', '上海市浦东新区', 1797822120000),
    ('22222222-0000-4000-8000-000000000002', '00000000-0000-4000-8000-000000000002', 2, 1797896880000, 'ARRIVED_AT_HUB', '到达北京转运中心', '北京市转运中心', 1797896880000),
    ('22222222-0000-4000-8000-000000000003', '00000000-0000-4000-8000-000000000002', 3, 1797902100000, 'OUT_FOR_DELIVERY', '到达网点，正在派送', '北京市海淀区学院路网点', 1797902100000),
    ('33333333-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000003', 1, 1797892200000, 'PICKED_UP', '已揽收', '北京市大兴区', 1797892200000),
    ('33333333-0000-4000-8000-000000000002', '00000000-0000-4000-8000-000000000003', 2, 1797906000000, 'ARRIVED_AT_HUB', '到达分拣中心，准备发往上海', '北京亚洲一号分拣中心', 1797906000000),
    ('44444444-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000004', 1, 1797901500000, 'PICKED_UP', '已揽收', '浙江省杭州市西湖区', 1797901500000)
ON CONFLICT (id) DO NOTHING;
