package com.dzc.expressagent.express.entity;

import com.dzc.expressagent.express.enums.TrackingStatus;
import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.Table;
import lombok.AllArgsConstructor;
import lombok.Data;

/** 运单主表实体（express_waybills）。一票快递一行，当前状态冗余自最新轨迹节点。 */
@Data
@AllArgsConstructor
@Table("express_waybills")
public class Waybill {

    @Id
    @Column(comment = "运单 id，应用生成 uuid")
    private String id;

    @Column(comment = "快递单号，入库前归一化（去空格、转大写）")
    private String trackingNo;

    @Column(comment = "承运商编码，指向 express_carriers.code")
    private String carrierCode;

    @Column(comment = "当前统一状态码（与最新轨迹节点一致）")
    private TrackingStatus statusCode;

    @Column(comment = "创建时间，毫秒时间戳（UTC）")
    private Long createdAt;

    @Column(comment = "最后更新时间，毫秒时间戳（UTC）")
    private Long updatedAt;
}
