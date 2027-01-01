package com.dzc.expressagent.express.template;

import com.dzc.expressagent.express.entity.Carrier;
import com.dzc.expressagent.express.entity.TrackingEvent;
import com.dzc.expressagent.express.entity.Waybill;
import org.springframework.util.PropertyPlaceholderHelper;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 快递轨迹播报模板：文案与数据拼装分离，调整播报格式只需改本类常量。 */
public final class TrajectoryTemplate {

    private static final PropertyPlaceholderHelper PLACEHOLDER =
            new PropertyPlaceholderHelper("${", "}");

    /** 轨迹节点时间的展示时区与格式（库内存 UTC 毫秒，展示按北京时间）。 */
    private static final DateTimeFormatter EVENT_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("Asia/Shanghai"));

    /** 整票播报模板：${nodes} 为各节点行按 NODE 模板渲染后以换行连接的结果。 */
    private static final String TRAJECTORY = """
            ${carrier} ${trackingNo}，当前状态：${status}，共 ${count} 个节点：
            ${nodes}""";

    /** 单个轨迹节点模板。 */
    private static final String NODE = "[${time}] ${place} ${action}";

    /** 单号为空话术。 */
    private static final String MISSING_TRACKING_NO = "请提供完整的快递单号。";

    /** 单号格式不合法话术。 */
    private static final String INVALID_TRACKING_NO = "请一次提供一个完整、只含字母和数字的快递单号。";

    /** 查无此单话术。 */
    private static final String NOT_FOUND = "查无此单：没有找到单号 ${trackingNo} 的轨迹记录，请核对单号后重试。";

    /** 运单存在但没有任何轨迹节点时的提示话术。 */
    private static final String EMPTY = "单号 ${trackingNo} 暂无轨迹节点，请稍后重试。";

    private TrajectoryTemplate() {
    }

    /** 按轨迹模板渲染整票播报文本；节点按 seq 升序传入，最后一个节点即当前状态。 */
    public static String render(Waybill waybill, Carrier carrier, List<TrackingEvent> events) {
        TrackingEvent latest = events.getLast();
        String nodes = events.stream()
                .map(TrajectoryTemplate::renderNode)
                .collect(Collectors.joining("\n"));
        Map<String, String> values = Map.of(
                "carrier", carrier.getName(),
                "trackingNo", waybill.getTrackingNo(),
                "status", latest.getAction(),
                "count", String.valueOf(events.size()),
                "nodes", nodes);
        return PLACEHOLDER.replacePlaceholders(TRAJECTORY, values::get);
    }

    /** 单号为空话术。 */
    public static String missingTrackingNo() {
        return MISSING_TRACKING_NO;
    }

    /** 单号格式不合法话术。 */
    public static String invalidTrackingNo() {
        return INVALID_TRACKING_NO;
    }

    /** 查无此单话术。 */
    public static String notFound(String trackingNo) {
        return PLACEHOLDER.replacePlaceholders(NOT_FOUND, Map.of("trackingNo", trackingNo)::get);
    }

    /** 无轨迹节点话术。 */
    public static String empty(String trackingNo) {
        return PLACEHOLDER.replacePlaceholders(EMPTY, Map.of("trackingNo", trackingNo)::get);
    }

    /** 按节点模板渲染单行轨迹。 */
    private static String renderNode(TrackingEvent event) {
        Map<String, String> values = Map.of(
                "time", EVENT_TIME_FORMATTER.format(Instant.ofEpochMilli(event.getEventTime())),
                "place", event.getLocation() == null ? "" : event.getLocation(),
                "action", event.getAction());
        return PLACEHOLDER.replacePlaceholders(NODE, values::get);
    }
}
