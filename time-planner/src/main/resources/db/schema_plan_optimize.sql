-- =====================================================
-- 学习计划优化：周末投入字段 + 任务完成标准字段（可重复执行）
-- 只新增列，不改动已有表结构与数据
-- 兼容 MySQL 8.0.12（不支持 ADD COLUMN IF NOT EXISTS）
-- =====================================================
USE time_planner;

-- study_plan 新增 weekend_hours（NULL=兼容存量 7 日均摊，0=周末不学习，>0=周末/周中拆分）
SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'study_plan' AND COLUMN_NAME = 'weekend_hours');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE study_plan ADD COLUMN weekend_hours DECIMAL(4,1) NULL COMMENT ''周末可投入小时数，NULL 兼容存量 7 日均摊，0 表示周末不安排学习''',
  'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- plan_task 新增 completion_criteria
SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'plan_task' AND COLUMN_NAME = 'completion_criteria');
SET @sql = IF(@col_exists = 0,
  'ALTER TABLE plan_task ADD COLUMN completion_criteria VARCHAR(500) NULL COMMENT ''完成标准：做完哪些题/产出什么/通过什么自测''',
  'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
