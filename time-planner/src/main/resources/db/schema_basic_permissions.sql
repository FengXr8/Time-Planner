-- =====================================================
-- 基础功能权限种子（可重复执行）
-- 为普通用户预置四大基础模块权限，并同步给管理员
-- 只新增权限数据，不改动任何已有表结构
-- =====================================================
USE time_planner;

-- 基础权限码
INSERT IGNORE INTO `permission` (`code`, `name`, `description`) VALUES
    ('timeblock:view', '查看时间记录', '查看自己的时间块记录'),
    ('timeblock:edit', '维护时间记录', '新增、修改、删除自己的时间块'),
    ('task:view',      '查看每日清单', '查看自己的每日任务清单'),
    ('task:edit',      '维护每日清单', '新增、修改、完成、删除每日任务'),
    ('plan:create',    '创建学习计划', '创建目标并生成学习计划'),
    ('plan:view',      '查看学习计划', '查看自己的计划、版本与进度'),
    ('plan:edit',      '编辑学习计划', '编辑、确认、暂停、重排学习计划'),
    ('stats:view',     '查看统计报表', '查看自己的时间与任务统计'),
    ('category:view',  '查看时间分类', '读取时间分类字典'),
    ('category:edit',  '维护时间分类', '新增、修改、删除自己的时间分类');

-- 普通用户：基础功能权限
INSERT IGNORE INTO `role_permission` (`role_id`, `permission_id`)
SELECT r.`id`, p.`id` FROM `role` r JOIN `permission` p
WHERE r.`code` = 'ROLE_USER'
  AND p.`code` IN ('timeblock:view', 'timeblock:edit', 'task:view', 'task:edit',
                   'plan:create', 'plan:view', 'plan:edit', 'stats:view',
                   'category:view', 'category:edit');

-- 管理员：同步拥有新增的基础权限（原有全量授权语句不会自动覆盖后续新增权限码）
INSERT IGNORE INTO `role_permission` (`role_id`, `permission_id`)
SELECT r.`id`, p.`id` FROM `role` r JOIN `permission` p
WHERE r.`code` = 'ROLE_ADMIN'
  AND p.`code` IN ('timeblock:view', 'timeblock:edit', 'task:view', 'task:edit',
                   'plan:create', 'plan:view', 'plan:edit', 'stats:view',
                   'category:view', 'category:edit');
