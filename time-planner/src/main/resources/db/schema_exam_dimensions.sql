-- 模块 D v2 第一波：EXAM 骨架改造
-- 给 exam_type_config 增加「专属维度声明」与「诊断模块清单」两列（幂等，旧库可重复执行）
-- 红线：维度是否出现、选项取值全部由本配置声明，代码不硬编码任何考试的维度取值；
--       本波只建读取机制，教资行的种子数据由第二波补充，两列为空时对应问句静默跳过。
USE time_planner;

DROP PROCEDURE IF EXISTS `sp_add_exam_dimensions`;

DELIMITER $$

CREATE PROCEDURE `sp_add_exam_dimensions`()
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME = 'exam_type_config'
           AND COLUMN_NAME = 'dimensions'
    ) THEN
        ALTER TABLE `exam_type_config`
            ADD COLUMN `dimensions` JSON NULL
            COMMENT 'EXAM 专属维度声明（有序）：[{"key":"stage","label":"学段","options":["幼儿园","小学"],"multi":false}]，key 对应槽位名；为空则该问句跳过';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME = 'exam_type_config'
           AND COLUMN_NAME = 'diagnosis_modules'
    ) THEN
        ALTER TABLE `exam_type_config`
            ADD COLUMN `diagnosis_modules` JSON NULL
            COMMENT '诊断自评模块清单：["职业理念","教育法律法规",...]，供 DIAGNOSIS 网格使用；为空则诊断阶段跳过';
    END IF;
END$$

DELIMITER ;

CALL `sp_add_exam_dimensions`();
DROP PROCEDURE `sp_add_exam_dimensions`;

-- 自检
-- SELECT COLUMN_NAME, DATA_TYPE, IS_NULLABLE FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA='time_planner' AND TABLE_NAME='exam_type_config'
--   AND COLUMN_NAME IN ('dimensions','diagnosis_modules');
