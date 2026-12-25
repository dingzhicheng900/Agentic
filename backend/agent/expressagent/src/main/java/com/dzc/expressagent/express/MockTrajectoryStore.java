package com.dzc.expressagent.express;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 内存模拟轨迹库：固定单号与节点，演示和测试用，不接真实快递 API。 */
@Component
public final class MockTrajectoryStore {

    /** 一条轨迹节点：发生时间、动作、地点。 */
    @Schema(description = "一条快递轨迹节点")
    public record Node(

            @Schema(description = "节点发生时间，格式 yyyy-MM-dd HH:mm", example = "2026-12-20 09:12")
            String time,

            @Schema(description = "节点动作，即该节点的物流状态描述；最后一个节点的动作就是整票快递的当前状态", example = "已签收，签收人：本人")
            String action,

            @Schema(description = "节点发生的地点", example = "杭州市西湖区")
            String place) {
    }

    /** 一票快递：单号、承运方、节点列表，最后一个节点即当前状态。 */
    @Schema(description = "一票快递的完整物流轨迹")
    public record Trajectory(

            @Schema(description = "快递单号，库内唯一键；存取前经 normalize 归一化（去空格、统一大写）", example = "SF1234567890")
            String trackingNo,

            @Schema(description = "承运方名称", example = "顺丰速运")
            String carrier,

            @Schema(description = "轨迹节点列表，按时间先后排列，不为空，最后一个节点即当前状态")
            List<Node> nodes) {
    }

    private static final Map<String, Trajectory> DATA = new LinkedHashMap<>();

    static {
        put(new Trajectory("SF1234567890", "顺丰速运", List.of(
                new Node("2026-12-20 09:12", "已揽收", "广东省深圳市南山区"),
                new Node("2026-12-20 21:40", "离开深圳市，发往杭州转运中心", "深圳市转运中心"),
                new Node("2026-12-21 08:05", "到达杭州转运中心", "杭州市转运中心"),
                new Node("2026-12-21 15:20", "到达网点，正在派送", "杭州市西湖区文新网点"),
                new Node("2026-12-21 18:44", "已签收，签收人：本人", "杭州市西湖区"))));
        put(new Trajectory("YTO9876543210", "圆通速递", List.of(
                new Node("2026-12-21 11:02", "已揽收", "上海市浦东新区"),
                new Node("2026-12-22 07:48", "到达北京转运中心", "北京市转运中心"),
                new Node("2026-12-22 09:15", "到达网点，正在派送", "北京市海淀区学院路网点"))));
        put(new Trajectory("JD7788990011", "京东物流", List.of(
                new Node("2026-12-22 06:30", "已揽收", "北京市大兴区"),
                new Node("2026-12-22 10:20", "到达分拣中心，准备发往上海", "北京亚洲一号分拣中心"))));
        put(new Trajectory("ZTO5566778899", "中通快递", List.of(
                new Node("2026-12-22 09:05", "已揽收", "浙江省杭州市西湖区"))));
    }

    private static void put(Trajectory trajectory) {
        DATA.put(normalize(trajectory.trackingNo()), trajectory);
    }

    /** 归一化单号：去空格、统一大写。 */
    public static String normalize(String trackingNo) {
        return trackingNo == null ? "" : trackingNo.trim().toUpperCase();
    }

    public Optional<Trajectory> find(String trackingNo) {
        return Optional.ofNullable(DATA.get(normalize(trackingNo)));
    }

    /** 播报文本：承运方、单号、当前状态与全部节点；查无此单时给固定话术，不编造。 */
    public String describe(String trackingNo) {
        return find(trackingNo)
                .map(this::render)
                .orElse("查无此单：没有找到单号 " + normalize(trackingNo) + " 的轨迹记录，请核对单号后重试。");
    }

    private String render(Trajectory trajectory) {
        Node latest = trajectory.nodes().getLast();
        StringBuilder text = new StringBuilder(trajectory.carrier()).append(' ')
                .append(trajectory.trackingNo()).append("，当前状态：").append(latest.action())
                .append("，共 ").append(trajectory.nodes().size()).append(" 个节点：");
        for (Node node : trajectory.nodes()) {
            text.append('\n').append('[').append(node.time()).append("] ")
                    .append(node.place()).append(' ').append(node.action());
        }
        return text.toString();
    }
}
