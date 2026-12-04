-- =====================================================
-- 手动清单计划（第三种计划形态）表结构增量（可重复执行）
-- 背景：用户自己填目标标题 + 截止日期，自由增删阶段与任务；
--       确认时不预先下发任何 daily_task，打卡那一刻才按需投影一条已完成的 daily_task。
-- 幂等：information_schema 预检 + 存储过程包裹，重复执行无副作用。
--
-- 【执行顺序】两个 ALTER 必须在任何依赖新列的语句（含注释外的查询/校验 SQL）之前执行，
--             否则列不存在时 SELECT 会报 1054 Unknown column。
-- 【daily_task.source】新增取值 'MANUAL_PLAN'（手动清单计划的打卡投影）。
--             表结构无需改动：source 为 VARCHAR(20)，'MANUAL_PLAN' 仅 11 字符；
--             且该列无 CHECK 约束，历史 'MANUAL'/'PLAN' 语义不受影响。
-- 【daily_task 唯一键】uk_plan_task_date(plan_task_id, task_date) 不含 deleted 列，
--             因此撤销打卡（逻辑删）后同日重新打卡必须走 ON DUPLICATE KEY UPDATE 复活，
--             纯 INSERT 会因唯一键静默失败 —— 见 ManualPlanProjectionMapper。
-- =====================================================
USE time_planner;

DELIMITER $$

DROP PROCEDURE IF EXISTS `sp_add_manual_plan_columns`$$
CREATE PROCEDURE `sp_add_manual_plan_columns`()
BEGIN
    -- ① 计划形态：AI_GENERATED（存量 AI 表单/对话生成） / MANUAL（手动清单计划）
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME = 'study_plan'
           AND COLUMN_NAME = 'create_mode'
    ) THEN
        ALTER TABLE `study_plan`
            ADD COLUMN `create_mode` VARCHAR(16) NOT NULL DEFAULT 'AI_GENERATED'
            COMMENT '创建形态：AI_GENERATED-AI生成 MANUAL-手动清单计划' AFTER `generator`;
    END IF;

    -- ② 手动清单计划的打卡时刻（AI 计划仍为 NULL，不影响既有链路）
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME = 'plan_task'
           AND COLUMN_NAME = 'completed_at'
    ) THEN
        ALTER TABLE `plan_task`
            ADD COLUMN `completed_at` DATETIME NULL
            COMMENT '手动清单计划打卡时刻（可补记，允许过去时间；AI 计划为 NULL）' AFTER `status`;
    END IF;
END$$

DELIMITER ;

CALL `sp_add_manual_plan_columns`();
DROP PROCEDURE `sp_add_manual_plan_columns`;

-- 自检（应各返回 1 行）：
-- SELECT COLUMN_NAME, COLUMN_DEFAULT FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA='time_planner' AND TABLE_NAME='study_plan' AND COLUMN_NAME='create_mode';
-- SELECT COLUMN_NAME FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA='time_planner' AND TABLE_NAME='plan_task' AND COLUMN_NAME='completed_at';
