package com.dzc.a2aagents.order.agent;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

/** 订单查询工具：数据与 mastercontrol 原 MockOrderAgent 保持一致。 */
@Slf4j
@Service
public class OrderTools {

    @Tool(description = "按订单号查询订单，返回商品名称与运单号；查不到时返回未查到订单的提示。")
    public String queryOrder(@ToolParam(description = "订单号，例如 1024") String orderNo) {
        String result = switch (orderNo == null ? "" : orderNo.strip()) {
            case "1024" -> "订单 1024，商品为蓝色书包，运单号 SF073921。";
            case "2048" -> "订单 2048，商品为黑色钢笔，运单号 YT006518。";
            default -> "未查到订单，请核对订单号。";
        };
        log.info("查询订单完成 orderNo={} result={}", orderNo, result);
        return result;
    }
}
