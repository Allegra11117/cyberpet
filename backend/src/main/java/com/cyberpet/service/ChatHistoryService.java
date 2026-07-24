package com.cyberpet.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cyberpet.mapper.ChatMessageMapper;
import com.cyberpet.model.ChatMessage;
import com.cyberpet.model.ChatMessageEntity;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 聊天历史服务 —— 基于 MySQL 数据库的多用户存储。
 *
 * <p>将原来的 JSON 文件存储升级为 MySQL + MyBatis-Plus，
 * 所有操作均关联用户 ID，实现多用户隔离。</p>
 *
 * <p>对外暴露的 DTO 仍然是 {@link ChatMessage}（role + content + timestamp），
 * 内部转换为 {@link ChatMessageEntity} 进行持久化。</p>
 */
@Service
public class ChatHistoryService {

    private final ChatMessageMapper chatMessageMapper;

    /** 默认用户 ID，用于未登录场景（兼容旧前端） */
    public static final long DEFAULT_USER_ID = 1L;

    /** 单次加载的最大历史消息条数 */
    private static final int MAX_HISTORY_SIZE = 200;

    public ChatHistoryService(ChatMessageMapper chatMessageMapper) {
        this.chatMessageMapper = chatMessageMapper;
    }

    // ==================== 多用户 API ====================

    /**
     * 加载指定用户全部聊天历史（最多 200 条，按时间升序）。
     *
     * @param userId 用户 ID
     * @return 消息列表，无历史时返回空列表
     */
    public List<ChatMessage> loadAll(Long userId) {
        LambdaQueryWrapper<ChatMessageEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(ChatMessageEntity::getUserId, userId)
               .orderByAsc(ChatMessageEntity::getTimestamp)
               .last("LIMIT " + MAX_HISTORY_SIZE);

        List<ChatMessageEntity> entities = chatMessageMapper.selectList(wrapper);
        return entities.stream()
                .map(e -> new ChatMessage(e.getRole(), e.getContent(), e.getTimestamp()))
                .collect(Collectors.toList());
    }

    /**
     * 追加一条消息到指定用户的聊天记录。
     *
     * @param userId  用户 ID
     * @param message 待保存的消息
     */
    public void append(Long userId, ChatMessage message) {
        ChatMessageEntity entity = toEntity(userId, message);
        chatMessageMapper.insert(entity);
    }

    /**
     * 批量保存消息（先删后插，替换指定用户全部历史）。
     *
     * @param userId   用户 ID
     * @param messages 完整消息列表
     */
    public void saveAll(Long userId, List<ChatMessage> messages) {
        // 先删除该用户全部旧记录
        LambdaQueryWrapper<ChatMessageEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(ChatMessageEntity::getUserId, userId);
        chatMessageMapper.delete(wrapper);

        // 批量插入新记录
        if (messages != null && !messages.isEmpty()) {
            List<ChatMessageEntity> entities = messages.stream()
                    .map(m -> toEntity(userId, m))
                    .collect(Collectors.toList());
            for (ChatMessageEntity entity : entities) {
                chatMessageMapper.insert(entity);
            }
        }
    }

    /**
     * 清空指定用户的聊天历史。
     *
     * @param userId 用户 ID
     */
    public void clear(Long userId) {
        LambdaQueryWrapper<ChatMessageEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(ChatMessageEntity::getUserId, userId);
        chatMessageMapper.delete(wrapper);
    }

    /**
     * 获取指定用户的聊天消息总数。
     *
     * @param userId 用户 ID
     * @return 消息总数
     */
    public long count(Long userId) {
        LambdaQueryWrapper<ChatMessageEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(ChatMessageEntity::getUserId, userId);
        return chatMessageMapper.selectCount(wrapper);
    }

    // ==================== 兼容旧 API（无参版本，使用默认用户） ====================

    /**
     * 加载默认用户的聊天历史（兼容旧前端调用）。
     */
    public List<ChatMessage> loadAll() {
        return loadAll(DEFAULT_USER_ID);
    }

    /**
     * 追加消息到默认用户（兼容旧前端调用）。
     */
    public void append(ChatMessage message) {
        append(DEFAULT_USER_ID, message);
    }

    /**
     * 批量保存到默认用户（兼容旧前端调用）。
     */
    public void saveAll(List<ChatMessage> messages) {
        saveAll(DEFAULT_USER_ID, messages);
    }

    /**
     * 清空默认用户历史（兼容旧前端调用）。
     */
    public void clear() {
        clear(DEFAULT_USER_ID);
    }

    // ==================== 内部工具方法 ====================

    /**
     * 将 ChatMessage DTO 转换为 ChatMessageEntity。
     */
    private ChatMessageEntity toEntity(Long userId, ChatMessage message) {
        ChatMessageEntity entity = new ChatMessageEntity();
        entity.setUserId(userId);
        entity.setRole(message.getRole());
        entity.setContent(message.getContent());
        entity.setTimestamp(message.getTimestamp());
        return entity;
    }
}
