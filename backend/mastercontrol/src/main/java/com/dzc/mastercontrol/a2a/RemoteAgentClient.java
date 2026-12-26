package com.dzc.mastercontrol.a2a;

import java.util.function.Consumer;

/** 按协议版本调用远端 A2A Agent 的统一入口。 */
public interface RemoteAgentClient {

    /** 该实现支持的协议版本：0.2.5 / 0.3 / 1.0。 */
    String protocol();

    /**
     * 发现远端卡片并流式发送任务，逐块回调进度，返回完整回答正文。
     *
     * @param baseUrl  远端基础地址，例如 http://127.0.0.1:18101
     * @param task     委派给远端的任务文本
     * @param progress 思考与正文增量回调
     * @return 完整回答正文
     * @throws RemoteAgentException 发现失败、版本不匹配、超时、远端报错或未返回正文
     */
    String ask(String baseUrl, String task, Consumer<RemoteChunk> progress);
}
