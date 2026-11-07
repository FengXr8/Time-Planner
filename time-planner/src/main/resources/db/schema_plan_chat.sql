-- =====================================================
-- 模块 D 对话壳（B1）：会话 / 消息 / 教材占位表 + study_plan 迁移 + 对话提示词种子
-- 依据《模块D-对话壳B1-实现方案》v1.4 §4.1 / §4.4
--
-- 执行方式（幂等，可重复跑）：
--   mysql -h127.0.0.1 -P3307 -uroot -proot < schema_plan_chat.sql
-- 注意：尾部迁移段使用存储过程 + SIGNAL，必须整段执行（DELIMITER 为 mysql 客户端指令），
--      任何一步失败都会中止脚本并报错，不允许"打印错误后继续部署"。
-- =====================================================
USE time_planner;

-- 会话表
CREATE TABLE IF NOT EXISTS `plan_chat_session` (
    `id`             BIGINT      NOT NULL AUTO_INCREMENT COMMENT '会话ID',
    `user_id`        BIGINT      NOT NULL COMMENT '所属用户',
    `stage`          VARCHAR(30) NOT NULL DEFAULT 'IDLE' COMMENT '流程位置（ChatStage）',
    `slots`          JSON        NULL COMMENT '已收集槽位（含 _v 版本号 / _pendingConfirm / _returnSummary）',
    `plan_id`        BIGINT      NULL COMMENT '关联计划ID（冗余展示；权威关联在 study_plan.chat_session_id）',
    `status`         VARCHAR(20) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/GENERATING/CLOSED',
    `degraded`       TINYINT(1)  NOT NULL DEFAULT 0 COMMENT '质量标记（非阶段）：连续2轮LLM降级置1',
    `degrade_streak` INT         NOT NULL DEFAULT 0 COMMENT '连续降级轮数（成功抽取清零）',
    `msg_count`      INT         NOT NULL DEFAULT 0 COMMENT '用户文本轮数（成功提交才+1；confirm不计；上限30）',
    `version`        INT         NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    `created_at`     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_user_status` (`user_id`, `status`)
) ENGINE = InnoDB COMMENT = '计划创建对话会话表';

-- 消息表（只追加不改写）
CREATE TABLE IF NOT EXISTS `plan_chat_message` (
    `id`            BIGINT      NOT NULL AUTO_INCREMENT COMMENT '消息ID',
    `session_id`    BIGINT      NOT NULL COMMENT '所属会话',
    `role`          VARCHAR(10) NOT NULL COMMENT 'USER/AGENT',
    `content`       TEXT        NOT NULL COMMENT '正文（服务端限长：普通2000，MATERIAL 5000）',
    `client_msg_id` VARCHAR(64) NULL COMMENT '会话内幂等键（USER必填、服务端校验；AGENT恒NULL）',
    `stage`         VARCHAR(30) NULL COMMENT '发出时所处阶段',
    `meta`          JSON        NULL COMMENT '结构化元数据（display 只读回显）',
    `created_at`    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_session_client_msg` (`session_id`, `client_msg_id`),
    KEY `idx_session` (`session_id`)
) ENGINE = InnoDB COMMENT = '计划创建对话消息表';

-- 教材表：B2（PDF 解析）预留，本期只建表不写入（MATERIAL 走 referenceMaterial 槽位）
CREATE TABLE IF NOT EXISTS `plan_material` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '教材ID',
    `plan_id`     BIGINT       NULL COMMENT '关联计划（对话期可为空）',
    `session_id`  BIGINT       NULL COMMENT '来源会话',
    `source_type` VARCHAR(20)  NOT NULL DEFAULT 'TEXT' COMMENT 'TEXT/PDF',
    `file_name`   VARCHAR(200) NULL COMMENT '原始文件名（PDF）',
    `content`     MEDIUMTEXT   NULL COMMENT '文本内容 / 解析结果',
    `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_plan` (`plan_id`),
    KEY `idx_session` (`session_id`)
) ENGINE = InnoDB COMMENT = '教材/大纲表（B2 预留）';

-- =====================================================
-- study_plan 迁移：chat_session_id / generation_attempt / generation_lease_until
-- 幂等：先查 information_schema 再 ALTER；冲突数据直接 SIGNAL 中止
-- =====================================================
DROP PROCEDURE IF EXISTS `sp_plan_chat_migrate`;

DELIMITER $$

CREATE PROCEDURE `sp_plan_chat_migrate`()
BEGIN
    -- ① 加列：chat_session_id
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'study_plan' AND COLUMN_NAME = 'chat_session_id'
    ) THEN
        ALTER TABLE `study_plan`
            ADD COLUMN `chat_session_id` BIGINT NULL COMMENT '对话会话ID（对话通道创建的计划）';
    END IF;

    -- ② 冲突预检：唯一键建立前确认没有重复的非空 chat_session_id
    --    必须放在加列之后：列不存在时 SELECT 会直接 1054 报错，而不是走 IF 分支
    IF EXISTS (
        SELECT 1 FROM `study_plan`
         WHERE `chat_session_id` IS NOT NULL
         GROUP BY `chat_session_id` HAVING COUNT(*) > 1
    ) THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = '迁移中止：study_plan.chat_session_id 存在重复值，请人工处理后再重跑（SELECT chat_session_id, COUNT(*) FROM study_plan WHERE chat_session_id IS NOT NULL GROUP BY chat_session_id HAVING COUNT(*)>1）';
    END IF;

    -- ③ 加列：generation_attempt
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'study_plan' AND COLUMN_NAME = 'generation_attempt'
    ) THEN
        ALTER TABLE `study_plan`
            ADD COLUMN `generation_attempt` INT NOT NULL DEFAULT 0 COMMENT '生成授权令牌（死任务接管 CAS；对话通道新建=1）';
    END IF;

    -- ④ 加列：generation_lease_until
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'study_plan' AND COLUMN_NAME = 'generation_lease_until'
    ) THEN
        ALTER TABLE `study_plan`
            ADD COLUMN `generation_lease_until` DATETIME NULL COMMENT '生成租约到期（授权时 now()+20min；仅对话触发路径写入）';
    END IF;

    -- ⑤ 唯一键：uk_chat_session（MySQL 唯一索引允许多个 NULL，表单通道历史计划零影响）
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.STATISTICS
         WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'study_plan' AND INDEX_NAME = 'uk_chat_session'
    ) THEN
        ALTER TABLE `study_plan`
            ADD UNIQUE KEY `uk_chat_session` (`chat_session_id`);
    END IF;
END$$

DELIMITER ;

CALL `sp_plan_chat_migrate`();
DROP PROCEDURE `sp_plan_chat_migrate`;

-- 迁移后自检（预期：三列齐、索引存在）
-- SELECT COLUMN_NAME, IS_NULLABLE, COLUMN_DEFAULT FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA='time_planner' AND TABLE_NAME='study_plan'
--    AND COLUMN_NAME IN ('chat_session_id','generation_attempt','generation_lease_until');
-- SELECT INDEX_NAME, COLUMN_NAME FROM information_schema.STATISTICS
--  WHERE TABLE_SCHEMA='time_planner' AND TABLE_NAME='study_plan' AND INDEX_NAME='uk_chat_session';

-- =====================================================
-- 对话层提示词种子（提示词永不硬编码；INSERT IGNORE 幂等）
-- scene 用 CHAT_INFER / CHAT_EXTRACT，便于 llm_call_log 按对话场景聚合
-- =====================================================
INSERT IGNORE INTO `prompt_template` (`code`, `version`, `scene`, `template_text`, `strategy_group`, `is_active`, `remark`) VALUES
('CHAT_GOAL_DETAIL', 1, 'CHAT_EXTRACT', '你是一名学习目标信息抽取器。只做抽取，不写计划、不回复用户、不做寒暄。

## 用户输入
{userText}

## 目标类型
{goalType}（EXAM = 升学/应试，SKILL = 技能练习）

## 抽取规则
1. goalDetail：把用户输入整理成一句目标描述（含院校/专业/分数目标/技能水平等关键信息），不超过 120 字，保留用户原意，不要补充用户没说的事实。
2. titleSuggestion：给这个目标起一个计划名称，不超过 30 字，格式「类型 · 关键信息」。
3. 若用户输入与学习目标无关（闲聊、抱怨、询问系统怎么用），needClarify = true，clarification 写一句内部提示（该字段不会展示给用户）。
4. 不要输出任何日期、不要编造院校或专业。

## 输出
严格输出 JSON，不要输出解释、不要使用 Markdown 代码块：
{"goalDetail":"...","titleSuggestion":"...","needClarify":false,"clarification":""}', NULL, 1, '对话层参与点②：目标详情抽取 v1'),
('CHAT_SUBJECT_INFER', 1, 'CHAT_INFER', '你是一名备考科目推断器。根据目标类型、目标名称、目标详情，给出 2~6 个备考科目或技能项。

## 目标
- 类型：{goalType}（EXAM = 升学/应试，SKILL = 技能练习）
- 名称：{goalTitle}
- 详情：{goalDetail}

## 规则
1. 升学/应试类：按国内考试常见科目拆分（如：思想政治理论、英语（一）、数学（一）、专业课）。
2. 技能类：按训练模块拆分（如：基础入门、专项练习、综合应用）。
3. 每项不超过 20 字；不要编号、不要括号解释、不要编造不存在的科目。
4. 不要输出日期与时间安排。

## 输出
严格输出 JSON，不要输出解释、不要使用 Markdown 代码块：
{"subjects":["科目1","科目2"],"basis":"一句话依据"}', NULL, 1, '对话层参与点①：科目推断 v1'),
('CHAT_HOURS_EXTRACT', 1, 'CHAT_EXTRACT', '你是一名学习投入时间抽取器。从用户输入中抽取「可投入学习时长」。

## 用户输入
{userText}

## 规则
1. amount 只填数字（可含小数）；unit 只能是 DAY（每天）或 WEEK（每周）。
2. 只做抽取与单位识别，不做任何换算（换算由系统完成）。
3. 用户没有给出明确数字，或语义含糊（如"尽量多""有空就学""看情况"）→ needClarify = true，amount 留空。
4. 不要编造数字，不要把"每天 2 小时"改写成每周小时数。

## 输出
严格输出 JSON，不要输出解释、不要使用 Markdown 代码块：
{"amount":2,"unit":"DAY","needClarify":false,"clarification":""}', NULL, 1, '对话层参与点②：每周投入抽取 v1');
