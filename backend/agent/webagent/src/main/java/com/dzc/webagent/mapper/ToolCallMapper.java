package com.dzc.webagent.mapper;

import com.dzc.webagent.entity.ToolCall;
import com.mybatisflex.core.BaseMapper;

/** 工具调用表：历史回放按消息取该轮全部工具调用；写入口在 SessionService 的事务落库里。 */
public interface ToolCallMapper extends BaseMapper<ToolCall> {
}
