-- =====================================================
-- RBAC 权限模块建表与初始化（可重复执行）
-- 设计：用户-角色-权限 多对多，user 表本身不存角色字段
-- =====================================================
USE time_planner;

-- 角色表
CREATE TABLE IF NOT EXISTS `role` (
    `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '角色ID',
    `code`         VARCHAR(50)  NOT NULL COMMENT '角色代码，如 ROLE_ADMIN / ROLE_USER',
    `name`         VARCHAR(50)  NOT NULL COMMENT '角色名称',
    `description`  VARCHAR(200) NULL COMMENT '角色说明',
    `created_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`      TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除：0-正常 1-已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_code` (`code`)
) ENGINE = InnoDB COMMENT ='角色表';

-- 权限表
CREATE TABLE IF NOT EXISTS `permission` (
    `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '权限ID',
    `code`         VARCHAR(100) NOT NULL COMMENT '权限代码，如 user:list',
    `name`         VARCHAR(50)  NOT NULL COMMENT '权限名称',
    `description`  VARCHAR(200) NULL COMMENT '权限说明',
    `created_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`      TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除：0-正常 1-已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_code` (`code`)
) ENGINE = InnoDB COMMENT ='权限表';

-- 用户-角色关联
CREATE TABLE IF NOT EXISTS `user_role` (
    `id`          BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`     BIGINT   NOT NULL COMMENT '用户ID',
    `role_id`     BIGINT   NOT NULL COMMENT '角色ID',
    `created_at`  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_role` (`user_id`, `role_id`)
) ENGINE = InnoDB COMMENT ='用户角色关联表';

-- 角色-权限关联
CREATE TABLE IF NOT EXISTS `role_permission` (
    `id`            BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键',
    `role_id`       BIGINT   NOT NULL COMMENT '角色ID',
    `permission_id` BIGINT   NOT NULL COMMENT '权限ID',
    `created_at`    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_role_permission` (`role_id`, `permission_id`)
) ENGINE = InnoDB COMMENT ='角色权限关联表';

-- ---------- 初始化角色 ----------
INSERT IGNORE INTO `role` (`code`, `name`, `description`) VALUES
    ('ROLE_ADMIN', '系统管理员', '负责用户账号管理、时间分类字典维护、大模型参数与降级开关管理'),
    ('ROLE_USER',  '普通用户',   '个人时间记录、学习计划、每日清单打卡与统计报表查阅');

-- ---------- 初始化权限 ----------
INSERT IGNORE INTO `permission` (`code`, `name`, `description`) VALUES
    ('user:list',      '查看账号列表', '管理员可查看系统内已注册账号'),
    -- 分类为用户私有，普通用户同样持有写权限；管理员若做公共字典另立 category:dict:edit
    ('category:edit',  '维护时间分类', '新增、修改、删除自己的时间分类（分类为用户私有）'),
    ('llm:config',     '配置大模型服务', '管理员可配置大模型服务参数与降级开关（模块 D 启用）');

-- ---------- 管理员拥有全部权限 ----------
INSERT IGNORE INTO `role_permission` (`role_id`, `permission_id`)
SELECT r.`id`, p.`id` FROM `role` r JOIN `permission` p
WHERE r.`code` = 'ROLE_ADMIN';

-- ---------- 已有账号补齐普通用户角色 ----------
INSERT IGNORE INTO `user_role` (`user_id`, `role_id`)
SELECT u.`id`, r.`id` FROM `user` u JOIN `role` r WHERE r.`code` = 'ROLE_USER' AND u.`deleted` = 0;

-- ---------- 指定管理员：test01 ----------
INSERT IGNORE INTO `user_role` (`user_id`, `role_id`)
SELECT u.`id`, r.`id` FROM `user` u JOIN `role` r
WHERE r.`code` = 'ROLE_ADMIN' AND u.`username` = 'test01';
