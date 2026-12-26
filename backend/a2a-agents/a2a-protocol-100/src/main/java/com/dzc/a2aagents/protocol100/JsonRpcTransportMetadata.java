package com.dzc.a2aagents.protocol100;

import org.a2aproject.sdk.server.TransportMetadata;
import org.a2aproject.sdk.spec.TransportProtocol;

/** 声明本服务提供 JSONRPC 传输：AgentCardValidator 通过 ServiceLoader 发现它后，卡片校验才放行。 */
public final class JsonRpcTransportMetadata implements TransportMetadata {

    @Override
    public String getTransportProtocol() {
        return TransportProtocol.JSONRPC.asString();
    }

    @Override
    public boolean isAvailable() {
        return true;
    }
}
