-- 模块 D v2 第二波：EXAM 专属采集维度持久化
-- study_plan 增加 exam_dimensions JSON 列（幂等）
-- 设计取舍：用单 JSON 列而非 5 个独立列 —— 维度由 exam_type_config 声明，
--           新增考试维度（如考研的院校/学硕专硕）不需要再改表，与「配置驱动」原则一致。
-- 结构：{"stage":"高中","examScope":"笔试","passedSubjects":"科目一 综合素质","intensity":"保底过2科","moduleDiagnosis":"..."}
USE time_planner;

DROP PROCEDURE IF EXISTS `sp_add_study_plan_exam_dimensions`;

DELIMITER $$

CREATE PROCEDURE `sp_add_study_plan_exam_dimensions`()
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME = 'study_plan'
           AND COLUMN_NAME = 'exam_dimensions'
    ) THEN
        ALTER TABLE `study_plan`
            ADD COLUMN `exam_dimensions` JSON NULL
            COMMENT 'EXAM 专属采集维度键值（配置声明驱动，表单通道为 NULL）：stage/examScope/passedSubjects/intensity/moduleDiagnosis' AFTER `reference_material`;
    END IF;
END$$

DELIMITER ;

CALL `sp_add_study_plan_exam_dimensions`();
DROP PROCEDURE `sp_add_study_plan_exam_dimensions`;

-- 自检
-- SELECT COLUMN_NAME, DATA_TYPE FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA='time_planner' AND TABLE_NAME='study_plan' AND COLUMN_NAME='exam_dimensions';
