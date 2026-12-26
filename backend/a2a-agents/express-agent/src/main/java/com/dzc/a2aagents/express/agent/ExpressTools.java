package com.dzc.a2aagents.express.agent;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

/** 快递查询工具：数据与 mastercontrol 原 MockExpressAgent 保持一致。 */
@Slf4j
@Service
public class ExpressTools {

    @Tool(description = "按运单号查询物流状态；查不到时返回未查到物流的提示。")
    public String queryExpress(@ToolParam(description = "运单号，例如 SF073921") String trackingNo) {
        String result = switch (trackingNo == null ? "" : trackingNo.strip()) {
            case "SF073921" -> "运单 SF073921 正在派送，预计今天下午送达。";
            case "YT006518" -> "运单 YT006518 已到达分拨中心，预计明天送达。";
            default -> "未查到物流，请核对运单号。";
        };
        log.info("查询物流完成 trackingNo={} result={}", trackingNo, result);
        return result;
    }
}
