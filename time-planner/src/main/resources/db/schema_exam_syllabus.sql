-- 模块 D v2 第二波：教资纵深场景
-- 给 exam_type_config 增加「节级大纲」与「对话轮数预算」两列（幂等，旧库可重复执行）
-- 红线：科目结构 / 模块 / 章节 / 分值权重全部由配置声明，代码零硬编码；
--       大纲为空时 MATERIAL 不预置默认材料，轮数预算为 0 表示沿用全局上限。
USE time_planner;

DROP PROCEDURE IF EXISTS `sp_add_exam_syllabus`;

DELIMITER $$

CREATE PROCEDURE `sp_add_exam_syllabus`()
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME = 'exam_type_config'
           AND COLUMN_NAME = 'syllabus'
    ) THEN
        ALTER TABLE `exam_type_config`
            ADD COLUMN `syllabus` JSON NULL
            COMMENT '节级大纲：{"科目名":{"modules":[{"name":"模块","weight":15,"chapters":["章节"]}]}}；placeholder=true 表示仅框架，需用户 MATERIAL 粘贴；为空则不预置默认材料';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME = 'exam_type_config'
           AND COLUMN_NAME = 'dialogue_budget'
    ) THEN
        ALTER TABLE `exam_type_config`
            ADD COLUMN `dialogue_budget` INT NOT NULL DEFAULT 0
            COMMENT '该考试场景的对话轮数预算（声明值，0 表示未声明；运行时上限仍由全局 max-msg-count 控制）';
    END IF;
END$$

DELIMITER ;

CALL `sp_add_exam_syllabus`();
DROP PROCEDURE `sp_add_exam_syllabus`;

-- 自检
-- SELECT COLUMN_NAME, DATA_TYPE, COLUMN_DEFAULT FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA='time_planner' AND TABLE_NAME='exam_type_config'
--   AND COLUMN_NAME IN ('syllabus','dialogue_budget');
