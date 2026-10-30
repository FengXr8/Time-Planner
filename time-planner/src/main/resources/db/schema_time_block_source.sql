-- =====================================================
-- 模块 C 补记关联迁移（可重复执行）
-- 背景：早期补记把任务 ID 写在备注里（打卡补记[#任务ID]：内容），
--       既污染备注文本，也让备注承担了关联职责。
-- 目标：任务 ID 迁到 time_block.source（形如 task:29），备注只保留「打卡补记：内容」。
-- 说明：只做数据迁移，不改动任何表结构；新写入的数据由后端按 taskId 自动落 source。
-- =====================================================
USE time_planner;

-- 先回填 source（此时 note 仍是旧格式，可从中取任务 ID），再清洗备注。
-- MySQL 的 SET 按从左到右求值，后一项会看到前一项已更新的值，故顺序不可颠倒。
UPDATE `time_block`
SET `source` = CONCAT('task:', REGEXP_SUBSTR(`note`, '[0-9]+')),
    `note`   = CONCAT('打卡补记：', REGEXP_REPLACE(`note`, '^打卡补记\\[#\\d+\\]：', ''))
WHERE `deleted` = 0
  AND `note` LIKE '打卡补记[#%';

-- 校验：迁移后不应再存在带 [#任务ID] 标记的备注
SELECT COUNT(*) AS remain_legacy_notes
FROM `time_block`
WHERE `deleted` = 0
  AND `note` LIKE '打卡补记[#%';
