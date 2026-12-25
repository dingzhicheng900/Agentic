package com.dzc.expressagent.express;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

/** 提供给模型的查询工具：按单号查模拟轨迹库。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExpressTools {

    private final MockTrajectoryStore store;

    /** 该工具挂在 ChatClient 的 defaultTools 上，由模型在播报前自行调用。 */
    @Tool(description = "按快递单号查询轨迹。返回承运方、当前状态和节点列表；查不到时返回查无此单话术。")
    public String queryTrajectory(@ToolParam(description = "快递单号，例如 SF1234567890") String trackingNo) {
        long startedAt = System.nanoTime();
        String result = store.describe(trackingNo);
        log.info("查询快递轨迹完成，单号：{}，耗时：{}ms，结果：{}",
                trackingNo, (System.nanoTime() - startedAt) / 1_000_000, result);
        return result;
    }
}
