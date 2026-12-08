-- 模块 D v2 第六波：下架"裸行"考试配置（纯数据，幂等）
-- 背景：PSC / NCRE_2 / SOFT_TESTER / LEGAL_EXAM 四行 dimensions、syllabus 均为 NULL，
--       判型命中后会产出零领域知识的浅计划。置 is_active=0 后这些目标回归 UNSUPPORTED 优雅拒绝，
--       supportedExamList 不再展示；待铺数据波次补齐维度与大纲后再激活。
USE time_planner;

UPDATE `exam_type_config`
   SET `is_active` = 0
 WHERE `exam_code` IN ('PSC', 'NCRE_2', 'SOFT_TESTER', 'LEGAL_EXAM');

-- 自检（应返回 4 行 is_active=0）
-- SELECT exam_code, display_name, is_active FROM exam_type_config
--  WHERE exam_code IN ('PSC','NCRE_2','SOFT_TESTER','LEGAL_EXAM');

-- 回滚（人工执行，铺数据后逐条启用）：
-- UPDATE exam_type_config SET is_active = 1 WHERE exam_code = 'PSC';
-- UPDATE exam_type_config SET is_active = 1 WHERE exam_code = 'NCRE_2';
-- UPDATE exam_type_config SET is_active = 1 WHERE exam_code = 'SOFT_TESTER';
-- UPDATE exam_type_config SET is_active = 1 WHERE exam_code = 'LEGAL_EXAM';
