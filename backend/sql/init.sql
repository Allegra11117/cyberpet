-- ============================================================
-- CyberPet 多用户架构 - 数据库初始化脚本
-- 适用：MySQL 8.0+
-- ============================================================

CREATE DATABASE IF NOT EXISTS cyberpet
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_unicode_ci;

USE cyberpet;

-- ============================================================
-- 1. 用户表
-- ============================================================
CREATE TABLE IF NOT EXISTS `user` (
    `id`            BIGINT          NOT NULL AUTO_INCREMENT  COMMENT '用户主键',
    `username`      VARCHAR(64)     NOT NULL                 COMMENT '用户名（登录用）',
    `nickname`      VARCHAR(128)    DEFAULT NULL             COMMENT '昵称（桌宠称呼主人用）',
    `password_hash` VARCHAR(256)    NOT NULL                 COMMENT '密码哈希（BCrypt）',
    `avatar_url`    VARCHAR(512)    DEFAULT NULL             COMMENT '头像URL',
    `status`        TINYINT         NOT NULL DEFAULT 1       COMMENT '状态：1=正常 0=禁用',
    `created_at`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_username` (`username`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户表';

-- ============================================================
-- 2. 聊天消息记录表
-- ============================================================
CREATE TABLE IF NOT EXISTS `chat_message` (
    `id`            BIGINT          NOT NULL AUTO_INCREMENT  COMMENT '消息主键',
    `user_id`       BIGINT          NOT NULL                 COMMENT '所属用户ID',
    `role`          VARCHAR(16)     NOT NULL                 COMMENT '角色：user / assistant',
    `content`       TEXT            NOT NULL                 COMMENT '消息内容',
    `timestamp`     BIGINT          NOT NULL                 COMMENT '消息时间戳（毫秒）',
    `created_at`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '记录创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_user_id` (`user_id`),
    KEY `idx_user_timestamp` (`user_id`, `timestamp`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='聊天消息记录表';

-- ============================================================
-- 3. 插入默认测试用户（密码: cyberpet123）
--    BCrypt 哈希: $2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy
--    生产环境请务必修改密码！
-- ============================================================
INSERT INTO `user` (`username`, `nickname`, `password_hash`) VALUES
('default', '主人', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy')
ON DUPLICATE KEY UPDATE `username` = `username`;
