-- =====================================================
-- 模块 D：学习计划管理（LLM 生成 → 预览编辑，边界 = 到 DRAFT 为止）
-- 严格照抄《创新盘详细设计与全程路线图》§3 的 6 张表 DDL
-- daily_task 已由模块 C 创建（含 uk_plan_task_date 幂等键），本文件不重建
-- 附 EXAM_PLAN / SKILL_PLAN 两套提示词模板种子（is_active=1，INSERT IGNORE 幂等）
-- =====================================================
USE time_planner;

-- 学习计划主表（目标建模 + 状态机 + 版本）
CREATE TABLE IF NOT EXISTS `study_plan` (
    `id`                 BIGINT       NOT NULL AUTO_INCREMENT COMMENT '计划ID',
    `user_id`            BIGINT       NOT NULL COMMENT '所属用户',
    `title`              VARCHAR(100) NOT NULL COMMENT '目标标题（如：2027考研英语一）',
    `goal_type`          VARCHAR(20)  NOT NULL COMMENT '目标类型：EXAM-应试 SKILL-技能',
    `category_id`        BIGINT       NULL COMMENT '关联时间分类表（学习类，统计聚合用）',
    `deadline`           DATE         NOT NULL COMMENT '考试/截止日期',
    `weekly_hours`       DECIMAL(4,1) NOT NULL COMMENT '每周可投入小时数',
    `base_level`         VARCHAR(20)  NOT NULL DEFAULT 'BASIC' COMMENT '基础：ZERO/BASIC/INTERMEDIATE/ADVANCED',
    `subjects`           JSON         NULL COMMENT '科目数组，如 ["高数","英语","政治"]',
    `reference_material` TEXT         NULL COMMENT '参考资料/大纲要点（粘贴框，应对大纲时效）',
    `status`             VARCHAR(20)  NOT NULL DEFAULT 'GENERATING' COMMENT '状态机：GENERATING/DRAFT/CONFIRMED/PAUSED/COMPLETED/FAILED',
    `generator`          VARCHAR(20)  NULL COMMENT '实际生成者：LLM/RULE（降级留痕）',
    `current_version`    INT          NOT NULL DEFAULT 1 COMMENT '当前生效版本（重排确认后+1）',
    `created_at`         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`            TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除',
    PRIMARY KEY (`id`),
    KEY `idx_user` (`user_id`)
) ENGINE = InnoDB COMMENT ='学习计划表';

-- 阶段表（意图层）
CREATE TABLE IF NOT EXISTS `plan_phase` (
    `id`         BIGINT      NOT NULL AUTO_INCREMENT COMMENT '阶段ID',
    `plan_id`    BIGINT      NOT NULL COMMENT '所属计划',
    `version`    INT         NOT NULL DEFAULT 1 COMMENT '版本号',
    `seq`        INT         NOT NULL COMMENT '阶段序号（从1开始）',
    `name`       VARCHAR(100) NOT NULL COMMENT '阶段名（如：基础巩固期）',
    `goal`       VARCHAR(500) NULL COMMENT '阶段目标描述',
    `created_at` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_plan_version` (`plan_id`, `version`)
) ENGINE = InnoDB COMMENT ='计划阶段表';

-- 计划任务表（意图层产物 + 下发状态回流，含复习任务）
CREATE TABLE IF NOT EXISTS `plan_task` (
    `id`                 BIGINT       NOT NULL AUTO_INCREMENT COMMENT '任务ID',
    `plan_id`            BIGINT       NOT NULL COMMENT '所属计划',
    `phase_id`           BIGINT       NOT NULL COMMENT '所属阶段',
    `version`            INT          NOT NULL DEFAULT 1 COMMENT '版本号（重排留档）',
    `subject`            VARCHAR(50)  NULL COMMENT '科目',
    `title`              VARCHAR(200) NOT NULL COMMENT '任务标题（具体到科目与内容单元）',
    `est_minutes`        INT          NOT NULL COMMENT '预估时长（分钟）',
    `priority`           TINYINT      NOT NULL DEFAULT 2 COMMENT '优先级：1核心 2重要 3可选',
    `is_review`          TINYINT      NOT NULL DEFAULT 0 COMMENT '是否复习任务：0否 1是',
    `review_of_task_id`  BIGINT       NULL COMMENT '复习哪个源任务（is_review=1 时必填）',
    `review_round`       TINYINT      NULL COMMENT '第几轮复习：1/2/3/4',
    `dispensed_date`     DATE         NULL COMMENT '已下发到的日期（NULL=未下发）',
    `status`             VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING待下发/DISPENSED已下发/DONE已完成(打卡回流)/DELAYED延期/CUT被裁剪/ARCHIVED历史版本',
    `created_at`         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_plan_version` (`plan_id`, `version`),
    KEY `idx_plan_status` (`plan_id`, `status`)
) ENGINE = InnoDB COMMENT ='计划任务表';

-- 提示词模板表（永不硬编码红线；对比实验的多策略并存）
CREATE TABLE IF NOT EXISTS `prompt_template` (
    `id`            BIGINT      NOT NULL AUTO_INCREMENT COMMENT '模板ID',
    `code`          VARCHAR(50) NOT NULL COMMENT '模板编码：EXAM_PLAN/SKILL_PLAN/REPLAN',
    `version`       INT         NOT NULL COMMENT '模板版本号',
    `scene`         VARCHAR(20) NOT NULL COMMENT '场景：EXAM应试/SKILL练习/REPLAN重排',
    `template_text` TEXT        NOT NULL COMMENT '模板正文（含{占位符}）',
    `strategy_group` VARCHAR(50) NULL COMMENT '实验分组S1~S4（业务模板为NULL）',
    `is_active`     TINYINT     NOT NULL DEFAULT 0 COMMENT '业务调用取 is_active=1 的最新版',
    `remark`        VARCHAR(200) NULL COMMENT '备注',
    `created_at`    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_code_version` (`code`, `version`)
) ENGINE = InnoDB COMMENT ='提示词模板表';

-- LLM 调用日志（验收指标与对比实验的数据源）
CREATE TABLE IF NOT EXISTS `llm_call_log` (
    `id`                BIGINT      NOT NULL AUTO_INCREMENT COMMENT '日志ID',
    `user_id`           BIGINT      NULL COMMENT '触发用户',
    `plan_id`           BIGINT      NULL COMMENT '关联计划',
    `template_id`       BIGINT      NULL COMMENT '使用的模板',
    `scene`             VARCHAR(20) NULL COMMENT '场景',
    `experiment_tag`    VARCHAR(50) NULL COMMENT '实验标记（对比实验专用，业务调用为NULL）',
    `prompt_tokens`     INT         NULL COMMENT '输入token数',
    `completion_tokens` INT         NULL COMMENT '输出token数',
    `latency_ms`        INT         NULL COMMENT '耗时毫秒',
    `retry_count`       TINYINT     NOT NULL DEFAULT 0 COMMENT '重试次数',
    `parse_success`     TINYINT     NULL COMMENT '解析是否成功：1成功 0失败',
    `final_source`      VARCHAR(20) NULL COMMENT '最终来源：LLM/LLM_RETRY/RULE_FALLBACK',
    `error_msg`         VARCHAR(500) NULL COMMENT '失败原因',
    `raw_response`      TEXT        NULL COMMENT '原始返回（截断保存前2000字符，供排错与实验）',
    `created_at`        DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_plan` (`plan_id`),
    KEY `idx_exp` (`experiment_tag`)
) ENGINE = InnoDB COMMENT ='LLM调用日志表';

-- 重排留档（每次滚动重排的决策记录；实体类留模块 E，本步只建表）
CREATE TABLE IF NOT EXISTS `replan_log` (
    `id`                    BIGINT      NOT NULL AUTO_INCREMENT COMMENT '重排ID',
    `plan_id`               BIGINT      NOT NULL COMMENT '所属计划',
    `from_version`          INT         NOT NULL COMMENT '原版本',
    `to_version`            INT         NOT NULL COMMENT '新版本',
    `window_days`           INT         NOT NULL DEFAULT 14 COMMENT '统计窗口天数',
    `completion_rate`       DECIMAL(5,2) NULL COMMENT '窗口内任务完成率',
    `delayed_count`         INT         NULL COMMENT '延期任务数',
    `actual_daily_minutes`  INT         NULL COMMENT '窗口内实际日均学习分钟（time_block聚合）',
    `cut_task_ids`          JSON        NULL COMMENT '被裁剪任务ID数组',
    `advice`                TEXT        NULL COMMENT 'LLM重排建议原文（JSON）',
    `created_at`            DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_plan` (`plan_id`)
) ENGINE = InnoDB COMMENT ='重排留档表';

-- =====================================================
-- 提示词模板种子（is_active=1；重复执行靠 uk_code_version + INSERT IGNORE 幂等）
-- =====================================================
INSERT IGNORE INTO `prompt_template` (`code`, `version`, `scene`, `template_text`, `strategy_group`, `is_active`, `remark`) VALUES
('EXAM_PLAN', 1, 'EXAM', '你是一名资深备考规划师，擅长根据考生的基础与可用时间，制定可执行、可逐日拆分的备考计划。

## 考生目标
- 目标：{goalTitle}
- 类型：{goalType}
- 考试/截止日期：{deadline}（距今 {daysLeft} 天）
- 每周可投入：{weeklyHours} 小时（折合每日约 {dailyMinutes} 分钟）
- 当前基础：{baseLevel}
- 涉及科目：{subjects}
- 参考资料/大纲要点（可能为空）：{referenceMaterial}

## 你的任务
将目标拆解为循序渐进的阶段，并为每个阶段生成粒度适中的学习任务。任务总数不超过 60 个；任务总量受硬预算约束：全部任务的 estMinutes 之和不得超过 {budgetMinutes} 分钟。

## 领域约束（必须全部满足）
1. 阶段数量 3~5 个，阶段间目标递进（如：基础巩固 → 强化训练 → 真题演练 → 考前冲刺）。
2. 每个任务必须是单日可完成的原子学习单元，时长 30~180 分钟；标题必须具体到科目与内容单元（示例："高数·第一章极限：精讲例题+课后习题"），禁止"复习数学"这类笼统任务。
3. priority 取值：1=核心必做（约占任务量60%）、2=重要（约30%）、3=可选（约10%）。
4. 任务量按科目重要性与考生基础分配：基础薄弱的科目前置且占比更高。
5. 若 {daysLeft} < 30 天，压缩阶段数与任务总量，优先保真题演练与高频考点。
6. 不要输出任何具体日期，日期由系统排程器分配；你只负责"学什么、学多久、什么优先级"。
7. 严格按指定格式输出 JSON，不输出 JSON 以外的任何内容（包括解释与Markdown代码块标记）。', NULL, 1, '应试型计划模板 v1（设计文档 §5.1 全文）'),
('SKILL_PLAN', 1, 'SKILL', '你是一名资深技能学习教练，擅长根据学习者的基础与可用时间，制定可执行、可逐日拆分的技能训练计划。

## 学习者目标
- 目标：{goalTitle}
- 类型：{goalType}
- 目标日期：{deadline}（距今 {daysLeft} 天）
- 每周可投入：{weeklyHours} 小时（折合每日约 {dailyMinutes} 分钟）
- 当前基础：{baseLevel}
- 涉及科目/技能项：{subjects}
- 参考资料/大纲要点（可能为空）：{referenceMaterial}

## 你的任务
将目标拆解为循序渐进的阶段，并为每个阶段生成粒度适中的训练任务。任务总数不超过 60 个；任务总量受硬预算约束：全部任务的 estMinutes 之和不得超过 {budgetMinutes} 分钟。

## 领域约束（必须全部满足）
1. 阶段数量 3~5 个，阶段间目标递进（如：入门认知 → 基本功训练 → 进阶内容 → 展示/应用准备）。
2. 每个任务必须是单日可完成的原子训练单元，时长 20~90 分钟（技能学习靠短时高频）；标题必须具体到技能项与训练内容（示例："吉他·爬格子：节拍器60bpm四分音符基本功+音阶模进"），禁止"练习吉他"这类笼统任务。
3. priority 取值：1=核心必做（约占任务量60%）、2=重要（约30%）、3=可选（约10%）。
4. 任务量按技能项重要性与学习者基础分配：基础薄弱的项目前置且占比更高。
5. 同一科目/技能项每周至少出现 3 次重复训练任务，保证熟练度积累。
6. 若 {daysLeft} < 30 天，压缩阶段数与任务总量，优先保基本功训练与展示/应用准备。
7. 不要输出任何具体日期，日期由系统排程器分配；你只负责"练什么、练多久、什么优先级"。
8. 严格按指定格式输出 JSON，不输出 JSON 以外的任何内容（包括解释与Markdown代码块标记）。', NULL, 1, '练习型计划模板 v1（设计文档 §5.2 差异改写）');
