-- =====================================================
-- 模块 E：计划拆分与调度（可重复执行）
-- 只补一个索引，不改任何表结构
-- plan_task 的下发扫描条件是 (plan_id, version, status)，现有两个二级索引都无法同时覆盖三列
-- 执行前实测 EXPLAIN：idx_plan_version 命中后仍需 Using where 回表过滤 status
-- =====================================================
USE time_planner;

SET @idx_exists := (
    SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = 'time_planner'
      AND table_name   = 'plan_task'
      AND index_name   = 'idx_plan_ver_status'
);
SET @ddl := IF(@idx_exists = 0,
    'ALTER TABLE `plan_task` ADD INDEX `idx_plan_ver_status` (`plan_id`, `version`, `status`)',
    'SELECT ''idx_plan_ver_status already exists'' AS msg');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
