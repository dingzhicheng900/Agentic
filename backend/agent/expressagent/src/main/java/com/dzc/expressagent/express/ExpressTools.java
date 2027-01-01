package com.dzc.expressagent.express;

import com.dzc.expressagent.express.service.TrajectoryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

/** 提供给模型的查询工具：按单号查轨迹库。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExpressTools {

    private final TrajectoryService trajectoryService;

    @Tool(description = """
            按一个快递单号查询物流轨迹，用于核实包裹到哪了、是否派送或签收。
            查到时返回承运方、单号、当前状态和按时间从早到晚排列的全部节点，最后一个节点的动作即当前状态。
            未找到记录时返回“查无此单”。
            用户一次给出多个单号时，逐个调用本工具，不要把多个单号拼成一个参数。""")
    public String queryTrajectory(
            @ToolParam(description = "当前消息中明确给出的一个完整快递单号。保留字母前缀和前导零，只传单号本身，不含空格或其他单号。")
            String trackingNo) {
        long startedAt = System.nanoTime();
        String result = trajectoryService.describe(trackingNo);
        log.info("查询快递轨迹完成，单号：{}，耗时：{}ms，结果：{}",
                trackingNo, (System.nanoTime() - startedAt) / 1_000_000, result);
        return result;
    }
}
