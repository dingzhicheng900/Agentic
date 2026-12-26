package com.dzc.mastercontrol.agent;

final class MockExpressAgent {

    String query(String trackingNo) {
        return switch (trackingNo) {
            case "SF073921" -> "运单 SF073921 正在派送，预计今天下午送达。";
            case "YT006518" -> "运单 YT006518 已到达分拨中心，预计明天送达。";
            default -> "未查到物流，请核对运单号。";
        };
    }
}
