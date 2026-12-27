package com.dzc.expressagent.express.template;

import com.dzc.expressagent.express.MockTrajectoryStore.Node;
import com.dzc.expressagent.express.MockTrajectoryStore.Trajectory;
import org.springframework.util.PropertyPlaceholderHelper;

import java.util.Map;
import java.util.stream.Collectors;

/** 快递轨迹播报模板：文案与数据拼装分离，调整播报格式只需改本类常量。 */
public final class TrajectoryTemplate {

    private static final PropertyPlaceholderHelper PLACEHOLDER =
            new PropertyPlaceholderHelper("${", "}");

    /** 整票播报模板：${nodes} 为各节点行按 NODE 模板渲染后以换行连接的结果。 */
    private static final String TRAJECTORY = """
            ${carrier} ${trackingNo}，当前状态：${status}，共 ${count} 个节点：
            ${nodes}""";

    /** 单个轨迹节点模板。 */
    private static final String NODE = "[${time}] ${place} ${action}";

    private TrajectoryTemplate() {
    }

    /** 按轨迹模板渲染整票播报文本。 */
    public static String render(Trajectory trajectory) {
        Node latest = trajectory.nodes().getLast();
        String nodes = trajectory.nodes().stream()
                .map(TrajectoryTemplate::renderNode)
                .collect(Collectors.joining("\n"));
        Map<String, String> values = Map.of(
                "carrier", trajectory.carrier(),
                "trackingNo", trajectory.trackingNo(),
                "status", latest.action(),
                "count", String.valueOf(trajectory.nodes().size()),
                "nodes", nodes);
        return PLACEHOLDER.replacePlaceholders(TRAJECTORY, values::get);
    }

    /** 按节点模板渲染单行轨迹。 */
    private static String renderNode(Node node) {
        Map<String, String> values = Map.of(
                "time", node.time(),
                "place", node.place(),
                "action", node.action());
        return PLACEHOLDER.replacePlaceholders(NODE, values::get);
    }
}
