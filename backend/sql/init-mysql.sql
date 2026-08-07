-- CyberPet 数据库初始化脚本
-- 执行方式（把 <你的密码> 替换成实际密码）：
-- mysql -uroot -p<你的密码> < init-mysql.sql

CREATE DATABASE IF NOT EXISTS cyberpet
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE cyberpet;

-- 用户表
CREATE TABLE IF NOT EXISTS user (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '用户 ID',
    username    VARCHAR(64)  NOT NULL UNIQUE COMMENT '登录用户名',
    nickname    VARCHAR(64)  DEFAULT NULL COMMENT '昵称',
    password_hash VARCHAR(255) NOT NULL COMMENT 'BCrypt 密码哈希',
    avatar_url  VARCHAR(500) DEFAULT NULL COMMENT '头像 URL',
    status      TINYINT      DEFAULT 1 COMMENT '状态：1=正常 0=禁用',
    created_at  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户表';

-- 聊天消息表
CREATE TABLE IF NOT EXISTS chat_message (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '消息 ID',
    user_id     BIGINT       NOT NULL COMMENT '所属用户 ID',
    role        VARCHAR(32)  NOT NULL COMMENT '角色：user / assistant',
    content     TEXT         NOT NULL COMMENT '消息内容',
    timestamp   BIGINT       DEFAULT NULL COMMENT '消息时间戳（毫秒）',
    created_at  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    INDEX idx_user_id (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='聊天消息表';
