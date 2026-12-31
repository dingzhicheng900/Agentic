package com.dzc.meetingroom.entity;

import com.dzc.meetingroom.enums.BookingStatus;
import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.Table;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * 预订表实体（meeting_room_bookings）。id 是应用生成的 uuid；取消保留记录（status = CANCELED），
 * 便于取消幂等与审计；operationId 仅审计，幂等由有效预订的业务唯一条件保证。
 */
@Data
@AllArgsConstructor
@Table("meeting_room_bookings")
public class Booking {

    @Id
    @Column(comment = "预订 id，应用生成 uuid")
    private String id;

    @Column(comment = "预订所属用户 id（归属校验 ensureOwner 用；不建外键到 users）")
    private String userId;

    @Column(comment = "会议室 id，指向 meeting_rooms.id")
    private String roomId;

    @Column(comment = "预订日期")
    private LocalDate bookingDate;

    @Column(comment = "开始时间")
    private LocalTime startTime;

    @Column(comment = "结束时间（半开区间，不含）")
    private LocalTime endTime;

    @Column(comment = "参会人数")
    private Integer attendees;

    @Column(comment = "预订状态：ACTIVE 有效 | CANCELED 已取消")
    private BookingStatus status;

    @Column(comment = "本次业务操作 id，仅用于审计，可空")
    private String operationId;

    @Column(comment = "创建时间，毫秒时间戳（UTC）")
    private Long createdAt;

    @Column(comment = "最后更新时间，毫秒时间戳（UTC）")
    private Long updatedAt;
}
