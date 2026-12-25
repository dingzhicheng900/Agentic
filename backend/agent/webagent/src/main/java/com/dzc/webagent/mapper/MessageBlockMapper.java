package com.dzc.webagent.mapper;

import com.dzc.webagent.entity.MessageBlock;
import com.mybatisflex.core.BaseMapper;

/** 消息块表：历史回放按消息取该轮的有序块序列；写入口在 SessionService 的事务落库里。 */
public interface MessageBlockMapper extends BaseMapper<MessageBlock> {
}
