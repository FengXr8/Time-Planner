-- =====================================================
-- 模块 C：每日清单与打卡（可重复执行）
-- daily_task：计划下发时靠 (plan_task_id, task_date) 唯一键保证幂等；
--             手工任务 plan_task_id 为 NULL，不受该约束影响（MySQL 允许多个 NULL）
-- checkin_stat：每日统计快照，streak 存“当日结算值”，当前连续天数由接口按口径计算
-- 只新增表，不改动任何已有表结构
-- =====================================================
USE time_planner;

-- 每日任务表
CREATE TABLE IF NOT EXISTS `daily_task` (
    `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '任务ID',
    `user_id`      BIGINT       NOT NULL COMMENT '所属用户',
    `task_date`    DATE         NOT NULL COMMENT '任务日期',
    `title`        VARCHAR(200) NOT NULL COMMENT '任务标题',
    `source`       VARCHAR(20)  NOT NULL DEFAULT 'MANUAL' COMMENT '来源：MANUAL-手工 PLAN-计划下发',
    `plan_task_id` BIGINT       NULL COMMENT '关联计划任务（source=PLAN 时必填）',
    `est_minutes`  INT          NULL COMMENT '预估时长（分钟）',
    `priority`     TINYINT      NULL COMMENT '优先级：1-核心 2-重要 3-可选',
    `status`       VARCHAR(20)  NOT NULL DEFAULT 'TODO' COMMENT '状态机：TODO-待办 DONE-完成 SKIPPED-跳过',
    `completed_at` DATETIME     NULL COMMENT '完成时间（进入 DONE 写入，离开 DONE 清空）',
    `sort_order`   INT          NOT NULL DEFAULT 0 COMMENT '排序号，小的在前',
    `created_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`      TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除：0-正常 1-已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_plan_task_date` (`plan_task_id`, `task_date`),
    KEY `idx_user_date` (`user_id`, `task_date`)
) ENGINE = InnoDB COMMENT ='每日任务表';

-- 每日打卡统计表（每日一行快照）
CREATE TABLE IF NOT EXISTS `checkin_stat` (
    `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '统计ID',
    `user_id`         BIGINT       NOT NULL COMMENT '所属用户',
    `stat_date`       DATE         NOT NULL COMMENT '统计日期',
    `total_count`     INT          NOT NULL DEFAULT 0 COMMENT '当天任务总数（不含逻辑删除）',
    `done_count`      INT          NOT NULL DEFAULT 0 COMMENT '已完成数',
    `skipped_count`   INT          NOT NULL DEFAULT 0 COMMENT '已跳过数（计入分母，不计入分子）',
    `completion_rate` DECIMAL(5,2) NOT NULL DEFAULT 0.00 COMMENT '完成率（百分比 0-100）',
    `success`         TINYINT      NOT NULL DEFAULT 0 COMMENT '当日是否达标：1-是 0-否',
    `streak`          INT          NOT NULL DEFAULT 0 COMMENT '截至当日结算的连续成功天数（当日失败为 0）',
    `created_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_date` (`user_id`, `stat_date`)
) ENGINE = InnoDB COMMENT ='每日打卡统计表';
