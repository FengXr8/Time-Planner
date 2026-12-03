-- =====================================================
-- 模块 C 补充：每日任务分段表（可重复执行）
-- 用于"主任务 + 分段子项"的任务拆分模型。
-- 与旧版拆分（独立 MANUAL 任务 + 标题追加"第N部分"）并存。
--
-- 设计要点：
--   1) 不做逻辑删除（无 deleted 列、实体不加 @TableLogic）：
--      调整拆分 / 取消拆分 / 删除主任务时物理删除分段行，
--      否则软删行占用 uk_task_seq 会导致重新插入报重复键。
--   2) created_at / updated_at 由数据库默认值维护，实体不映射。
--   3) 新 Mapper 放在 com.timeplanner.mapper，已被 @MapperScan 覆盖，无需改启动类。
-- =====================================================
USE time_planner;

CREATE TABLE IF NOT EXISTS `daily_task_segment` (
    `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '分段ID',
    `task_id`      BIGINT       NOT NULL COMMENT '所属 daily_task.id',
    `seq`          INT          NOT NULL COMMENT '段序，从 1 起',
    `est_minutes`  INT          NOT NULL COMMENT '本段预估时长（分钟），≥ 10',
    `status`       VARCHAR(20)  NOT NULL DEFAULT 'TODO' COMMENT '状态：TODO / DONE',
    `completed_at` DATETIME     NULL COMMENT '完成时间（进入 DONE 写入，离开 DONE 清空）',
    `created_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_task_seq` (`task_id`, `seq`),
    KEY `idx_task_id` (`task_id`)
) ENGINE = InnoDB COMMENT ='每日任务分段表';
