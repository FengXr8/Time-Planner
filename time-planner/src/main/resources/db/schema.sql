-- =====================================================
-- 时间规划系统 · 数据库初始化脚本（CP-1 阶段：仅用户相关表）
-- 后续模块的表随开发进度逐个追加
-- =====================================================
CREATE DATABASE IF NOT EXISTS time_planner
    DEFAULT CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE time_planner;

-- 用户表
CREATE TABLE IF NOT EXISTS `user` (
    `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '用户ID',
    `username`     VARCHAR(50)  NOT NULL COMMENT '用户名（登录账号；注册时由邮箱前缀自动生成）',
    `email`        VARCHAR(100) NULL COMMENT '邮箱（登录账号之一，注册必填；历史用户为 NULL）',
    `password`     VARCHAR(100) NOT NULL COMMENT '密码（BCrypt 加盐哈希）',
    `nickname`     VARCHAR(50)  NULL COMMENT '昵称',
    `created_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`      TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除：0-正常 1-已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_username` (`username`),
    UNIQUE KEY `uk_user_email` (`email`)
) ENGINE = InnoDB COMMENT ='用户表';

-- 用户画像表（供 LLM 上下文组装使用，FR-A2）
CREATE TABLE IF NOT EXISTS `user_profile` (
    `id`           BIGINT      NOT NULL AUTO_INCREMENT COMMENT '画像ID',
    `user_id`      BIGINT      NOT NULL COMMENT '所属用户',
    `wake_time`    TIME        NULL COMMENT '起床时间',
    `sleep_time`   TIME        NULL COMMENT '睡觉时间',
    `free_slots`   JSON        NULL COMMENT '每周空闲时段（JSON 数组，如 [{"day":1,"start":"19:00","end":"21:00"}]）',
    `preferences`  VARCHAR(500) NULL COMMENT '学习偏好描述',
    `created_at`   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_id` (`user_id`)
) ENGINE = InnoDB COMMENT ='用户画像表';
