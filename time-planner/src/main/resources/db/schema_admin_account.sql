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
