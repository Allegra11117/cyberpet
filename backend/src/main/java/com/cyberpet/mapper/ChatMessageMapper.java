package com.cyberpet.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cyberpet.model.ChatMessageEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * chat_message 表 Mapper 接口。
 */
@Mapper
public interface ChatMessageMapper extends BaseMapper<ChatMessageEntity> {
}
