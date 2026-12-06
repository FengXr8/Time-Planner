-- 模块 D v2 §6.1 第 2 条：任务类型字段承载
-- plan_task 增加 task_type 列（幂等）
-- 取值 INPUT/PRACTICE/RECITE/OUTPUT；可空——RULE 兜底生成与手工清单计划为 NULL，不参与 L2 校验
USE time_planner;

DROP PROCEDURE IF EXISTS `sp_add_plan_task_type`;

DELIMITER $$

CREATE PROCEDURE `sp_add_plan_task_type`()
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME = 'plan_task'
           AND COLUMN_NAME = 'task_type'
    ) THEN
        ALTER TABLE `plan_task`
            ADD COLUMN `task_type` VARCHAR(16) NULL
            COMMENT '任务类型 INPUT/PRACTICE/RECITE/OUTPUT；NULL=RULE 兜底或手工计划未标注，L2 跳过该项校验'
            AFTER `priority`;
    END IF;
END$$

DELIMITER ;

CALL `sp_add_plan_task_type`();
DROP PROCEDURE `sp_add_plan_task_type`;

-- 自检
-- SELECT COLUMN_NAME, DATA_TYPE, IS_NULLABLE FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA='time_planner' AND TABLE_NAME='plan_task' AND COLUMN_NAME='task_type';
