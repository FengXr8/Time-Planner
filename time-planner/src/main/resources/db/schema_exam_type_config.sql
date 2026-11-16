-- 考试类型配置（只存字段定义与"常见科目提示"，不存已核实的考试信息）
USE time_planner;

CREATE TABLE IF NOT EXISTS `exam_type_config` (
    `id`                   BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    `target_type`          VARCHAR(16) NOT NULL COMMENT 'POSTGRAD/CIVIL/CERT',
    `exam_code`            VARCHAR(32) NOT NULL COMMENT 'POSTGRAD_DEFAULT / CIVIL_NATIONAL / CERT_TEACHER ...',
    `display_name`         VARCHAR(64) NOT NULL COMMENT '展示名',
    `required_fields`      JSON        NOT NULL COMMENT '必填字段，如 ["school","college","major","enrollYear"]',
    `optional_fields`      JSON        NULL COMMENT '可选字段',
    `subject_suggestion`   JSON        NULL COMMENT '常见科目提示，UI 必须标"仅供参考，请以官方公告为准"',
    `prompt_template_code` VARCHAR(64) NULL COMMENT '预留：关联 prompt_template.code',
    `sort_order`           INT         NOT NULL DEFAULT 0,
    `is_active`            TINYINT     NOT NULL DEFAULT 1,
    `created_at`           DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`           DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_exam_code` (`exam_code`),
    KEY `idx_target_type` (`target_type`, `sort_order`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '考试信息配置（字段定义，非确定信息）';
