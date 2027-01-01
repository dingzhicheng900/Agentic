package com.dzc.expressagent.express.entity;

import com.dzc.expressagent.express.enums.TrackingStatus;
import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.Table;
import lombok.AllArgsConstructor;
import lombok.Data;

/** 轨迹节点表实体（express_tracking_events）。一运单多节点，按 seq 升序即时间线。 */
@Data
@AllArgsConstructor
@Table("express_tracking_events")
public class TrackingEvent {

    @Id
    @Column(comment = "节点 id，应用生成 uuid")
    private String id;

    @Column(comment = "所属运单，指向 express_waybills.id")
    private String waybillId;

    @Column(comment = "运单内节点顺序，从 1 开始；按事件时间升序分配")
    private Integer seq;

    @Column(comment = "节点发生时间，毫秒时间戳（UTC）")
    private Long eventTime;

    @Column(comment = "该节点统一状态码")
    private TrackingStatus statusCode;

    @Column(comment = "节点动作描述（对外展示文案），如 已签收，签收人：本人")
    private String action;

    @Column(comment = "节点发生地点，如 杭州市西湖区；可为空")
    private String location;

    @Column(comment = "入库时间，毫秒时间戳（UTC）")
    private Long createdAt;
}
