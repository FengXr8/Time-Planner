-- =====================================================
-- 模块 B：时间记录（可重复执行）
-- 分类：用户私有（预留 scope 字段，日后可切公共字典）
-- 时间块：1 分钟粒度，跨天由后端自动拆分存储
-- =====================================================
USE time_planner;

-- 时间分类（每个用户私有）
CREATE TABLE IF NOT EXISTS `category` (
    `id`          BIGINT      NOT NULL AUTO_INCREMENT COMMENT '分类ID',
    `user_id`     BIGINT      NOT NULL COMMENT '所属用户（私有分类）',
    `name`        VARCHAR(50) NOT NULL COMMENT '分类名称',
    `color`       VARCHAR(20) NOT NULL DEFAULT '#409EFF' COMMENT '展示色（时间轴/饼图）',
    `sort`        INT         NOT NULL DEFAULT 0 COMMENT '排序号，小的在前',
    `is_study`    TINYINT     NOT NULL DEFAULT 0 COMMENT '是否计入学习投入（模块 F 统计用）',
    `scope`       VARCHAR(20) NOT NULL DEFAULT 'user' COMMENT '预留：user-用户私有 public-公共字典',
    `description` VARCHAR(200) NULL COMMENT '备注',
    `created_at`  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`     TINYINT     NOT NULL DEFAULT 0 COMMENT '逻辑删除：0-正常 1-已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_name` (`user_id`, `name`),
    KEY `idx_user_sort` (`user_id`, `sort`)
) ENGINE = InnoDB COMMENT ='时间分类表';

-- 时间块
CREATE TABLE IF NOT EXISTS `time_block` (
    `id`               BIGINT      NOT NULL AUTO_INCREMENT COMMENT '时间块ID',
    `user_id`          BIGINT      NOT NULL COMMENT '所属用户',
    `category_id`      BIGINT      NOT NULL COMMENT '分类ID',
    `block_date`       DATE        NOT NULL COMMENT '归属日期（跨天拆分后每段各占一行）',
    `start_time`       DATETIME    NOT NULL COMMENT '开始时间',
    `end_time`         DATETIME    NOT NULL COMMENT '结束时间',
    `duration_minutes` INT         NOT NULL COMMENT '时长（分钟，落库便于统计）',
    `note`             VARCHAR(200) NULL COMMENT '备注',
    `source`           VARCHAR(20) NOT NULL DEFAULT 'manual' COMMENT '来源：manual-手工 template-模板 plan-计划下发',
    `created_at`       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`          TINYINT     NOT NULL DEFAULT 0 COMMENT '逻辑删除：0-正常 1-已删除',
    PRIMARY KEY (`id`),
    KEY `idx_user_date` (`user_id`, `block_date`),
    KEY `idx_user_start` (`user_id`, `start_time`)
) ENGINE = InnoDB COMMENT ='时间块表';
