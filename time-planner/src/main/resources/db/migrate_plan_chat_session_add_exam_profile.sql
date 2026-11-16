-- 幂等加列：exam_profile_json（旧库可重复执行）
USE time_planner;

DROP PROCEDURE IF EXISTS `sp_add_exam_profile`;

DELIMITER $$

CREATE PROCEDURE `sp_add_exam_profile`()
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME = 'plan_chat_session'
           AND COLUMN_NAME = 'exam_profile_json'
    ) THEN
        ALTER TABLE `plan_chat_session`
            ADD COLUMN `exam_profile_json` JSON NULL COMMENT 'EXAM_PROFILE 收集结果（目标院校/学段、科目接纳状态）';
    END IF;
END$$

DELIMITER ;

CALL `sp_add_exam_profile`();
DROP PROCEDURE `sp_add_exam_profile`;

-- 自检
-- SELECT COLUMN_NAME, DATA_TYPE, IS_NULLABLE FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA='time_planner' AND TABLE_NAME='plan_chat_session' AND COLUMN_NAME='exam_profile_json';
