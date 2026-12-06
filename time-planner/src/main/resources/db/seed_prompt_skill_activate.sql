-- 模块 D v2 第三波（轨道 B）：激活 SKILL_PLAN v2（v1 保留在库，可一键回滚）
-- 幂等：同 code 先全置 0，再把 version=2 置 1
USE time_planner;

UPDATE `prompt_template` SET `is_active` = 0 WHERE `code` = 'SKILL_PLAN';

UPDATE `prompt_template` SET `is_active` = 1 WHERE `code` = 'SKILL_PLAN' AND `version` = 2;

-- 自检（应返回 version=2 / is_active=1 一行）
-- SELECT code, version, is_active FROM prompt_template WHERE code = 'SKILL_PLAN' ORDER BY version;

-- 回滚（人工执行）：UPDATE prompt_template SET is_active = 0 WHERE code = 'SKILL_PLAN';
--                   UPDATE prompt_template SET is_active = 1 WHERE code = 'SKILL_PLAN' AND version = 1;
