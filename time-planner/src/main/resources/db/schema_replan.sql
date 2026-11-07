-- =====================================================
-- 模块 E 滚动重排：replan_log 幂等与审计字段（可重复执行）
-- 依据：《模块E-滚动重排-R1口径与文件清单.md》§6 / D9
-- request_id / snapshot_hash 历史行允许 NULL（幂等迁移友好），新行必填
-- uk_plan_request(plan_id, request_id)：相同 requestId 至多一个版本，NULL 不受约束
-- 执行前检查：历史行无 request_id 重复（应为空）
-- =====================================================
USE time_planner;

-- request_id
SET @col_req := (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = 'time_planner' AND table_name = 'replan_log' AND column_name = 'request_id'
);
SET @ddl_req := IF(@col_req = 0,
    'ALTER TABLE `replan_log` ADD COLUMN `request_id` VARCHAR(64) NULL COMMENT ''幂等请求ID（UUID，前端生成）'' AFTER `plan_id`',
    'SELECT ''request_id already exists'' AS msg');
PREPARE s1 FROM @ddl_req;
EXECUTE s1;
DEALLOCATE PREPARE s1;

-- snapshot_hash
SET @col_hash := (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = 'time_planner' AND table_name = 'replan_log' AND column_name = 'snapshot_hash'
);
SET @ddl_hash := IF(@col_hash = 0,
    'ALTER TABLE `replan_log` ADD COLUMN `snapshot_hash` CHAR(64) NULL COMMENT ''确认依据快照hash（SHA-256）'' AFTER `request_id`',
    'SELECT ''snapshot_hash already exists'' AS msg');
PREPARE s2 FROM @ddl_hash;
EXECUTE s2;
DEALLOCATE PREPARE s2;

-- Counts from the committed result are immutable audit data; retries must not infer them
-- from plan_task.status because a later replan archives that version.
SET @col_done := (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = 'time_planner' AND table_name = 'replan_log' AND column_name = 'result_done_count'
);
SET @ddl_done := IF(@col_done = 0,
    'ALTER TABLE `replan_log` ADD COLUMN `result_done_count` INT NULL COMMENT ''新版本已完成任务数'' AFTER `delayed_count`',
    'SELECT ''result_done_count already exists'' AS msg');
PREPARE s2a FROM @ddl_done;
EXECUTE s2a;
DEALLOCATE PREPARE s2a;

SET @col_dispensed := (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = 'time_planner' AND table_name = 'replan_log' AND column_name = 'result_dispensed_count'
);
SET @ddl_dispensed := IF(@col_dispensed = 0,
    'ALTER TABLE `replan_log` ADD COLUMN `result_dispensed_count` INT NULL COMMENT ''新版本已排期任务数'' AFTER `result_done_count`',
    'SELECT ''result_dispensed_count already exists'' AS msg');
PREPARE s2b FROM @ddl_dispensed;
EXECUTE s2b;
DEALLOCATE PREPARE s2b;

SET @col_delayed := (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = 'time_planner' AND table_name = 'replan_log' AND column_name = 'result_delayed_count'
);
SET @ddl_delayed := IF(@col_delayed = 0,
    'ALTER TABLE `replan_log` ADD COLUMN `result_delayed_count` INT NULL COMMENT ''新版本未排入任务数'' AFTER `result_dispensed_count`',
    'SELECT ''result_delayed_count already exists'' AS msg');
PREPARE s2c FROM @ddl_delayed;
EXECUTE s2c;
DEALLOCATE PREPARE s2c;

-- uk(plan_id, request_id)
SET @uk := (
    SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = 'time_planner' AND table_name = 'replan_log' AND index_name = 'uk_plan_request'
);
SET @ddl_uk := IF(@uk = 0,
    'ALTER TABLE `replan_log` ADD UNIQUE KEY `uk_plan_request` (`plan_id`, `request_id`)',
    'SELECT ''uk_plan_request already exists'' AS msg');
PREPARE s3 FROM @ddl_uk;
EXECUTE s3;
DEALLOCATE PREPARE s3;
