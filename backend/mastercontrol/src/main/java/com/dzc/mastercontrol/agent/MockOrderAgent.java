package com.dzc.mastercontrol.agent;

final class MockOrderAgent {

    String query(String orderNo) {
        return switch (orderNo) {
            case "1024" -> "订单 1024，商品为蓝色书包，运单号 SF073921。";
            case "2048" -> "订单 2048，商品为黑色钢笔，运单号 YT006518。";
            default -> "未查到订单，请核对订单号。";
        };
    }
}
