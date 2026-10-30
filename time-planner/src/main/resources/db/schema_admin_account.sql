-- =====================================================
-- 管理员账号维护 · 权限种子（可重复执行）
-- 只新增权限数据，不改动任何已有表结构
-- =====================================================
USE time_planner;

-- 新增权限：账号维护（新增账号 / 分配角色 / 重置密码）
INSERT IGNORE INTO `permission` (`code`, `name`, `description`) VALUES
    ('user:edit', '维护账号', '管理员可新增账号、分配角色、重置密码');

-- 授予管理员角色
INSERT IGNORE INTO `role_permission` (`role_id`, `permission_id`)
SELECT r.`id`, p.`id` FROM `role` r JOIN `permission` p
WHERE r.`code` = 'ROLE_ADMIN' AND p.`code` = 'user:edit';

-- 管理员账号补齐普通用户角色（幂等）：后续普通功能权限升级时管理员不落下
INSERT IGNORE INTO `user_role` (`user_id`, `role_id`)
SELECT ur.`user_id`, ru.`id`
FROM `user_role` ur
JOIN `role` ra ON ra.`id` = ur.`role_id` AND ra.`code` = 'ROLE_ADMIN'
JOIN `role` ru ON ru.`code` = 'ROLE_USER'
JOIN `user` u ON u.`id` = ur.`user_id` AND u.`deleted` = 0;
