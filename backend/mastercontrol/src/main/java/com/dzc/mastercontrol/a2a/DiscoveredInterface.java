package com.dzc.mastercontrol.a2a;

/** Nacos 卡片里的一个 JSONRPC 调用接口：协议归一化版本、完整端点 URL 与客户端发现卡片用的 base URL。 */
public record DiscoveredInterface(String protocol, String endpointUrl, String baseUrl) {
}
