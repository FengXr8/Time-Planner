-- =====================================================
-- 拾光笔记改版：user 表加 email 列（可重复执行）
-- 背景：注册卡片改为收集「昵称 / 邮箱 / 密码 / 确认密码」，
--       邮箱成为登录账号之一（登录兼容"用户名或邮箱"）；
--       username 由后端从邮箱前缀自动生成。
-- 说明：历史用户 email 保持 NULL（MySQL 唯一索引允许多个 NULL，零影响）。
-- 幂等：information_schema 预检 + 存储过程包裹，重复执行无副作用。
-- =====================================================
USE time_planner;

DELIMITER $$

DROP PROCEDURE IF EXISTS `sp_add_user_email`$$
CREATE PROCEDURE `sp_add_user_email`()
BEGIN
    -- ① 加列（不存在才加）
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME = 'user'
           AND COLUMN_NAME = 'email'
    ) THEN
        ALTER TABLE `user`
            ADD COLUMN `email` VARCHAR(100) NULL
            COMMENT '邮箱（登录账号之一，注册必填；历史用户为 NULL）' AFTER `username`;
    END IF;

    -- ② 建唯一键（不存在才建）
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.STATISTICS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME = 'user'
           AND INDEX_NAME = 'uk_user_email'
    ) THEN
        ALTER TABLE `user` ADD UNIQUE KEY `uk_user_email` (`email`);
    END IF;
END$$

DELIMITER ;

CALL `sp_add_user_email`();
DROP PROCEDURE `sp_add_user_email`;

-- 自检：应返回 1 行（email 列存在）且 IndexName 为 uk_user_email
-- SELECT COLUMN_NAME FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA='time_planner' AND TABLE_NAME='user' AND COLUMN_NAME='email';
-- SELECT INDEX_NAME FROM information_schema.STATISTICS
--  WHERE TABLE_SCHEMA='time_planner' AND TABLE_NAME='user' AND INDEX_NAME='uk_user_email';
