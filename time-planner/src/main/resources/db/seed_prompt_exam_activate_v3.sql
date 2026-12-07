-- 模块 D v2 第四波：激活 EXAM_PLAN v3（v1/v2 保留在库，可一键回滚）
-- 幂等：同 code 先全置 0，再把 version=3 置 1 —— 无论执行几次结果一致
USE time_planner;

UPDATE `prompt_template` SET `is_active` = 0 WHERE `code` = 'EXAM_PLAN';

UPDATE `prompt_template` SET `is_active` = 1 WHERE `code` = 'EXAM_PLAN' AND `version` = 3;

-- 自检（应返回 version=3 / is_active=1 一行）
-- SELECT code, version, is_active FROM prompt_template WHERE code = 'EXAM_PLAN' ORDER BY version;

-- 回滚（人工执行）：UPDATE prompt_template SET is_active = 0 WHERE code = 'EXAM_PLAN';
--                   UPDATE prompt_template SET is_active = 1 WHERE code = 'EXAM_PLAN' AND version = 2;
