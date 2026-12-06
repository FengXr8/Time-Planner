-- 模块 D v2 第二波：激活 EXAM_PLAN v2 提示词（v1 保留在库，可一键回滚）
-- 幂等：同 code 先全置 0，再把 version=2 置 1 —— 无论执行几次结果一致
-- 说明：CHAT_GOAL_TYPE_SUGGEST v2 维持 is_active=0（第二波不含 LLM 模糊判型增强，
--       判型仍走确定性白名单 resolveExamCode）
USE time_planner;

UPDATE `prompt_template` SET `is_active` = 0 WHERE `code` = 'EXAM_PLAN';

UPDATE `prompt_template` SET `is_active` = 1 WHERE `code` = 'EXAM_PLAN' AND `version` = 2;

-- 自检（应返回 version=2 / is_active=1 一行）
-- SELECT code, version, is_active FROM prompt_template WHERE code = 'EXAM_PLAN' ORDER BY version;

-- 回滚（人工执行）：UPDATE prompt_template SET is_active = 0 WHERE code = 'EXAM_PLAN';
--                   UPDATE prompt_template SET is_active = 1 WHERE code = 'EXAM_PLAN' AND version = 1;
