-- =====================================================
-- 学习计划删除权限（可重复执行）
-- 新增 plan:delete 权限码，并授予普通用户与管理员
-- 只新增权限数据，不改动任何表结构
-- =====================================================
USE time_planner;

-- 新增权限码
INSERT IGNORE INTO `permission` (`code`, `name`, `description`) VALUES
    ('plan:delete', '删除学习计划', '删除未下发（草稿/生成中/生成失败）的学习计划');

-- 普通用户：授予删除权限
INSERT IGNORE INTO `role_permission` (`role_id`, `permission_id`)
SELECT r.`id`, p.`id` FROM `role` r JOIN `permission` p
WHERE r.`code` = 'ROLE_USER'
  AND p.`code` = 'plan:delete';

-- 管理员：授予删除权限
INSERT IGNORE INTO `role_permission` (`role_id`, `permission_id`)
SELECT r.`id`, p.`id` FROM `role` r JOIN `permission` p
WHERE r.`code` = 'ROLE_ADMIN'
  AND p.`code` = 'plan:delete';
