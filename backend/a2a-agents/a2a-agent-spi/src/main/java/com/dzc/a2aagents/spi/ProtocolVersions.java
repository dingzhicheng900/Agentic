package com.dzc.a2aagents.spi;

import java.util.Set;

/** 支持的 A2A 协议版本与启动校验。 */
public final class ProtocolVersions {

    public static final String V025 = "0.2.5";
    public static final String V030 = "0.3";
    public static final String V100 = "1.0";
    public static final Set<String> SUPPORTED = Set.of(V025, V030, V100);

    private ProtocolVersions() {
    }

    /** 配置了不支持的值时启动失败，避免带病运行。 */
    public static String requireSupported(String protocol) {
        if (protocol == null || !SUPPORTED.contains(protocol)) {
            throw new IllegalStateException(
                    "不支持的 A2A 协议版本 a2a.protocol=" + protocol + "，可选值：" + SUPPORTED);
        }
        return protocol;
    }
}
