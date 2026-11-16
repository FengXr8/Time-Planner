# 模块 D · R1 代码片段与接入点

> 性质：**代码片段 + 接入点清单**（遵守"AI 不直接写业务代码"口径，不直接改动仓库业务代码）。
> 依据：`模块D-R1文件级改动清单.md`（v2.4 收缩口径）+ `模块D-目标分类与考试信息框架-设计方案.md`（v2.5）。
> 范围：**严格 R1 骨架**。链路 = 目标大类 → 具体考试 → 考试信息 → 现有生成链路；不联网、不缓存、考试信息不进入 LLM 提示词，仅 `overall → plan.base_level`。
> 编写日期：2026-11-13。

---

## 0. 先看这 6 条口径校正（与现有代码对齐）

方案文档写于对代码的部分假设之上，落地前必须按下面 6 条校正，否则片段粘不进去。

| # | 方案写法 | 现有代码事实 | 本文件采用 |
|---|---------|-------------|-----------|
| 1 | 新 `view.kind`（GOAL_TYPE_CHOICE 等） | `ChatView` 用的是 `control` 字段，且是闭集 `CHIPS/CHOICE_LIST/SUBJECT_EDITOR/DATE_PICKER/NUMBER/TEXTAREA/SUMMARY/NONE`（[ChatView.java](file:///d:/Course/毕设/time-planner/src/main/java/com/timeplanner/plan/chat/dto/ChatView.java#L9-L28)） | 新增 4 个 `control` 值：`GOAL_TYPE_CHOICE/GOAL_TYPE_SUGGEST/EXAM_PROFILE_INPUT/EXAM_PROFILE_CONFIRM` |
| 2 | 前端 `planChat.js` 加 exam profile API | 所有确定性操作共用一个端点 `POST /api/plan-chat/sessions/{id}/confirm`，靠 `opKind` 路由（[planChat.js](file:///d:/Course/毕设/time-planner-web/src/api/planChat.js#L29-L33)） | **不加新端点**；只加新 `opKind`。`planChat.js` 不动 |
| 3 | 方案 §4.2 加 `exam_profile_json` 列 | 会话提交走 `PlanChatSessionMapper.casUpdate`，SQL 只写 stage/slots/…（[PlanChatSessionMapper.java](file:///d:/Course/毕设/time-planner/src/main/java/com/timeplanner/plan/mapper/PlanChatSessionMapper.java#L25-L45)） | 必须额外改 `PlanChatSession`、Mapper、`ChatCommitService`、`Turn`（见 §3.0），否则列写不进去 |
| 4 | 方案 §2.2 只列 9 个修改文件 | 实际还少算了 `ChatViews`、`StageTexts`，且 `ChatConfirmOps` 是静态工具类，拿不到 Spring Bean | 本文件把 `ChatConfirmOps` 改成 `@Service` 实例（见 §3.6），并补 §3.0 的 5 个必要接入点 |
| 5 | v2.5 §3.2 恢复"按科目 ASSESS" | R1 清单 §0 明确 `AssessBySubjectCard`、`baseLevel JSON`、`CHAT_ASSESS_PARSED` 全部移 R3 | 本文件按 **R1 清单收缩口径**：ASSESS 只加"跳过/不确定"分支；按科目自评留 R3 |
| 6 | 旧 `GoalTypeHandler.match` 返回 EXAM/SKILL | 旧单测 `StageHandlerTest.goalTypeMapping` 断言 `"EXAM"`/`"SKILL"`（[StageHandlerTest.java](file:///d:/Course/毕设/time-planner/src/test/java/com/timeplanner/plan/chat/StageHandlerTest.java#L124-L136)） | 语义变更后这 3 行断言必须同步改为 `POSTGRAD`/`OTHER`。这是**计划内测试更新**，不是回归 |

### 0.1 阶段链路（R1 最终态）

```
IDLE → GOAL_TYPE → GOAL_DETAIL ─┬→ EXAM_PROFILE → SUBJECT_CONFIRM → DEADLINE
                                └→ SUBJECT_CONFIRM（OTHER，旧路径）      ↓
                    HABIT → ASSESS → MATERIAL → SUMMARY_CONFIRM → GENERATING
```

`SUBJECT_INFER` 保留为旧会话自愈的瞬时阶段，新链路不再主动进入。

### 0.2 本轮不碰

- `exam_info` 缓存表、`WebSearchGateway`、Tavily、来源核验；
- `PlanContext`、`LlmPlanGenerator`、`RulePlanGenerator`、`EXAM_PLAN` 提示词；
- `AuthController/JwtUtil/CryptoConfig/PermissionInterceptor/RbacService` 及登录注册前端。

---

## 1. C1 · DDL 与种子（4 个新文件，纯新增）

### 1.1 `time-planner/src/main/resources/db/schema_exam_type_config.sql`

```sql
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
```

### 1.2 `time-planner/src/main/resources/db/seed_exam_type_config.sql`

```sql
USE time_planner;

-- subject_suggestion 一律视为"演示用常见科目提示"，不是核实过的考试科目
INSERT IGNORE INTO `exam_type_config`
(`target_type`, `exam_code`, `display_name`, `required_fields`, `optional_fields`, `subject_suggestion`, `sort_order`)
VALUES
('POSTGRAD', 'POSTGRAD_DEFAULT',  '考研',           '["school","college","major","enrollYear"]', '["examDirection"]', NULL, 10),
('CIVIL',    'CIVIL_NATIONAL',    '国家公务员考试',  '["region","positionDirection"]',            '["enrollYear"]',    '["行测","申论"]', 20),
('CIVIL',    'CIVIL_PROVINCIAL',  '省级公务员考试',  '["region","positionDirection"]',            '["enrollYear"]',    '["行测","申论"]', 21),
('CIVIL',    'CIVIL_SELECTION',   '选调生',          '["region","positionDirection"]',            '["enrollYear"]',    '["行测","申论","综合知识"]', 22),
('CERT',     'CERT_TEACHER',      '教师资格证',      '["stage"]',                                  '["subject"]',       NULL, 30),
('CERT',     'CET_4',             '英语四级',        '[]',                                         NULL,                '["听力","阅读","写作","翻译"]', 31),
('CERT',     'CET_6',             '英语六级',        '[]',                                         NULL,                '["听力","阅读","写作","翻译"]', 32),
('CERT',     'PSC',               '普通话水平测试',  '[]',                                         NULL,                '["读单字","读词语","朗读短文","命题说话"]', 33),
('CERT',     'NCRE_2',            '计算机二级',      '[]',                                         NULL,                '["MS Office","C 语言","Python","Java"]', 34),
('CERT',     'SOFT_TESTER',       '软件测评师',      '[]',                                         NULL,                '["基础知识","应用技术"]', 35),
('CERT',     'LEGAL_EXAM',        '法律职业资格考试', '[]',                                        NULL,                '["客观题一","客观题二","主观题"]', 36);
```

> 种子里的 `subject_suggestion` 只能作为"常见科目提示"展示。UI 上必须固定显示 **"仅供参考，请以官方公告为准"**，不得写成"该考试科目为…"。

### 1.3 `time-planner/src/main/resources/db/migrate_plan_chat_session_add_exam_profile.sql`

```sql
-- 幂等加列：exam_profile_json（旧库可重复执行）
USE time_planner;

DROP PROCEDURE IF EXISTS `sp_add_exam_profile`;

DELIMITER $$

CREATE PROCEDURE `sp_add_exam_profile`()
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME = 'plan_chat_session'
           AND COLUMN_NAME = 'exam_profile_json'
    ) THEN
        ALTER TABLE `plan_chat_session`
            ADD COLUMN `exam_profile_json` JSON NULL COMMENT 'EXAM_PROFILE 收集结果（目标院校/学段、科目接纳状态）';
    END IF;
END$$

DELIMITER ;

CALL `sp_add_exam_profile`();
DROP PROCEDURE `sp_add_exam_profile`;

-- 自检
-- SELECT COLUMN_NAME, DATA_TYPE, IS_NULLABLE FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA='time_planner' AND TABLE_NAME='plan_chat_session' AND COLUMN_NAME='exam_profile_json';
```

> 说明：这是**新增迁移脚本**，不是修改既有 `schema_plan_chat.sql`，与仓库现有 `ALTER` 迁移口径一致。若答辩口径要求"完全不动既有表"，可退化为把 profile 存进 `slots.examProfile`（此时 §3.0 的 5 处接入点可省略），但本文件按 R1 清单的 `exam_profile_json` 方案给出。

### 1.4 `time-planner/src/main/resources/db/seed_prompt_chat_route_v2.sql`

```sql
USE time_planner;

INSERT IGNORE INTO `prompt_template`
(`code`, `version`, `scene`, `template_text`, `strategy_group`, `is_active`, `remark`) VALUES
('CHAT_GOAL_TYPE_SUGGEST', 1, 'CHAT_INFER',
'你是学习目标分类助手。读取用户的开场描述，返回 1~3 个候选分类。

## 用户输入
{userText}

## 规则
1. goalType 只能是 POSTGRAD（考研）/ CIVIL（考公）/ CERT（资格证书）/ OTHER（其他学习目标）。
2. confidence 是 0~1 的小数；不确定就给低分，不要为了凑候选抬高分数。
3. 只给候选与理由，不替用户做最终决定；不允许输出枚举以外的 goalType。
4. 用户明确说了"不考/不想考"的目标，不要把它列为候选。

## 输出
严格输出 JSON，不要解释、不要 Markdown 代码块：
{"candidates":[{"goalType":"POSTGRAD","confidence":0.9,"reason":"提到考研与院校"}]}',
NULL, 1, 'R1：自由文本分类建议（仅关键词未命中/否定/并列时调用）'),

('CHAT_GOAL_DETAIL_V2', 2, 'CHAT_EXTRACT',
'你是学习目标信息抽取器。只抽取目标详情与标题建议，**不推断科目**。

## 用户输入
{userText}

## 目标类型
{goalType}（POSTGRAD/CIVIL/CERT/OTHER，旧值 EXAM/SKILL 视为兼容输入）

## 规则
1. goalDetail：整理成一句目标描述（院校/专业/考试类型/学段/水平等），不超过 120 字，不补充用户没说的事实。
2. titleSuggestion：计划名称，不超过 30 字，格式「类型 · 关键信息」。
3. 闲聊或与学习目标无关 → needClarify=true，clarification 写内部提示（不展示给用户）。
4. 不要输出科目、日期、编造的院校或专业。

## 输出
严格输出 JSON，不要解释、不要 Markdown 代码块：
{"goalDetail":"...","titleSuggestion":"...","needClarify":false,"clarification":""}',
NULL, 1, 'R1：目标详情抽取 v2（去掉科目推断）'),

('CHAT_EXAM_PROFILE_ASK', 1, 'CHAT_EXTRACT',
'你是一个字段完整性检查器。只判断"还缺哪些字段"，不编造任何院校/专业/科目信息。

## 目标类型
{goalType}

## 已收集字段（JSON）
{fields}

## 规则
1. 只输出确实缺失的字段名，字段名必须是调用方给出的白名单。
2. hint 用一句话告诉用户接下来要补什么，不承诺任何官方信息。
3. 不允许输出或猜测字段值。

## 输出
严格输出 JSON，不要解释、不要 Markdown 代码块：
{"askFields":["school"],"hint":"请告诉我目标院校"}',
NULL, 1, 'R1：字段追问（预留，R1 由确定性规则判定，不调用）');
```

> `CHAT_EXAM_PROFILE_ASK` R1 只入种子、不调用：缺字段由 `ExamTypeService.required_fields` 确定性判定，避免多一次 LLM 失败面。

---

## 2. C2 · 新增 Java（7 个主文件 + 1 个配套 Mapper；另有 5 处持久化接入见 §3.0）

> 主文件按 R1 清单。`ExamTypeConfigMapper` 是清单漏算但缺了就读不到配置表的配套；`exam_profile_json` 的 5 处持久化接入放 §3.0。

### 2.1 `com/timeplanner/plan/chat/enums/GoalType.java`

```java
package com.timeplanner.plan.chat.enums;

import com.timeplanner.plan.chat.ChatApiException;

/**
 * 对话层目标大类。
 * 新值：POSTGRAD / CIVIL / CERT / OTHER。
 * 旧值 EXAM / SKILL 只允许读取兼容，不再新写入。
 */
public enum GoalType {

    POSTGRAD("POSTGRAD", "考研"),
    CIVIL("CIVIL", "考公"),
    CERT("CERT", "资格证书"),
    OTHER("OTHER", "其他学习目标"),

    /** 旧值：仅读取兼容，禁止新写入 */
    EXAM("EXAM", "升学考试"),
    SKILL("SKILL", "技能学习");

    private final String code;
    private final String label;

    GoalType(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    /** 是否走 EXAM_PROFILE 阶段 */
    public boolean isExamBranch() {
        return this == POSTGRAD || this == CIVIL || this == CERT;
    }

    /** 是否是用户可新选的四类（旧值不可再选） */
    public boolean isNewChoice() {
        return this == POSTGRAD || this == CIVIL || this == CERT || this == OTHER;
    }

    /**
     * 对话分流类型 → 生成器场景。唯一合法转换点。
     * 注意：study_plan.goal_type 仍只落 EXAM / SKILL。
     */
    public String toPlanGoalType() {
        return switch (this) {
            case POSTGRAD, CIVIL, CERT, EXAM -> "EXAM";
            case OTHER, SKILL -> "SKILL";
        };
    }

    /** 未知/空值拒绝：不猜测、不默认 */
    public static GoalType parse(String code) {
        GoalType type = parseOrNull(code);
        if (type == null) {
            throw new ChatApiException(400, "目标类型取值不正确，请重新选择");
        }
        return type;
    }

    /** 宽松解析（读取旧数据/容错用），未知值返回 null */
    public static GoalType parseOrNull(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String value = code.trim();
        for (GoalType type : values()) {
            if (type.code.equalsIgnoreCase(value)) {
                return type;
            }
        }
        return null;
    }
}
```

### 2.2 `com/timeplanner/plan/chat/dto/ExamSubject.java`

```java
package com.timeplanner.plan.chat.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 考试科目候选（R1 只有 USER_MANUAL 来源，sourceStatus 恒 UNVERIFIED） */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ExamSubject {

    public static final String SOURCE_UNVERIFIED = "UNVERIFIED";

    private String code;
    private String name;
    private String sourceUrl;
    private String sourceTitle;
    private String queriedAt;
    private String sourceStatus;
    private Boolean accepted;

    /** R1 手动输入科目 */
    public static ExamSubject manual(String name) {
        return new ExamSubject(null, name, null, null, null, SOURCE_UNVERIFIED, false);
    }
}
```

### 2.3 `com/timeplanner/plan/chat/dto/ExamProfile.java`

```java
package com.timeplanner.plan.chat.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * exam_profile_json 的强类型视图。
 * 权威源：subjects[]；slots.subjects 只是供旧生成器消费的投影。
 */
@Data
public class ExamProfile {

    private int schema = 1;
    private String goalType;
    private Map<String, String> fields = new LinkedHashMap<>();
    private List<ExamSubject> subjects = new ArrayList<>();
    private String sourceSummary = "用户手动填写";

    public static ExamProfile empty(String goalType) {
        ExamProfile profile = new ExamProfile();
        profile.setGoalType(goalType);
        return profile;
    }

    public boolean hasSubjects() {
        return subjects != null && !subjects.isEmpty();
    }

    /** 已确认科目名（有序）——投影一致性校验与 slots.subjects 的唯一比对源 */
    public List<String> acceptedNames() {
        List<String> names = new ArrayList<>();
        if (subjects == null) {
            return names;
        }
        for (ExamSubject subject : subjects) {
            if (subject != null && Boolean.TRUE.equals(subject.getAccepted())
                    && subject.getName() != null && !subject.getName().isBlank()) {
                names.add(subject.getName());
            }
        }
        return names;
    }
}
```

### 2.4 `com/timeplanner/plan/mapper/ExamTypeConfigMapper.java`（配套）

```java
package com.timeplanner.plan.mapper;

import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * exam_type_config 只读查询（表很小，按次查询，不做本地缓存，避免配置改动后不生效）。
 * 放在已扫描的 com.timeplanner.plan.mapper 包内，不改 @MapperScan 白名单。
 */
public interface ExamTypeConfigMapper {

    @Select("""
            SELECT target_type, exam_code, display_name, required_fields,
                   optional_fields, subject_suggestion, prompt_template_code
              FROM exam_type_config
             WHERE is_active = 1
             ORDER BY target_type, sort_order
            """)
    List<Map<String, Object>> selectActive();
}
```

### 2.5 `com/timeplanner/plan/chat/service/ExamTypeService.java`

```java
package com.timeplanner.plan.chat.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.timeplanner.plan.mapper.ExamTypeConfigMapper;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 读 exam_type_config：字段定义 + 常见科目提示。
 * 红线：subject_suggestion 只是"演示用提示"，不是核实过的考试信息。
 */
@Service
public class ExamTypeService {

    public record ExamTypeConfig(String targetType,
                                 String examCode,
                                 String displayName,
                                 List<String> requiredFields,
                                 List<String> optionalFields,
                                 List<String> subjectSuggestion,
                                 String promptTemplateCode) {
    }

    /** 教资学段 → 科目（R1 硬编码，R3 拆 cert_subject_map） */
    private static final Map<String, List<String>> TEACHER_STAGE_SUBJECTS = new LinkedHashMap<>();

    static {
        TEACHER_STAGE_SUBJECTS.put("幼儿园", List.of("综合素质", "保教知识与能力"));
        TEACHER_STAGE_SUBJECTS.put("小学", List.of("综合素质", "教育教学知识与能力"));
        TEACHER_STAGE_SUBJECTS.put("初中", List.of("综合素质", "教育知识与能力", "学科知识与教学能力"));
        TEACHER_STAGE_SUBJECTS.put("高中", List.of("综合素质", "教育知识与能力", "学科知识与教学能力"));
        TEACHER_STAGE_SUBJECTS.put("中职", List.of("综合素质", "教育知识与能力", "学科知识与教学能力"));
    }

    private static final Map<String, String> FIELD_LABELS = Map.of(
            "school", "目标院校",
            "college", "学院",
            "major", "专业",
            "enrollYear", "报考年份",
            "examDirection", "研究方向",
            "examSubtype", "考试类型",
            "region", "地区",
            "positionDirection", "岗位方向",
            "stage", "学段",
            "subject", "学科",
            "examCode", "证书类型"
    );

    private final ExamTypeConfigMapper mapper;
    private final ObjectMapper json;

    public ExamTypeService(ExamTypeConfigMapper mapper, ObjectMapper json) {
        this.mapper = mapper;
        this.json = json;
    }

    public static String fieldLabel(String key) {
        return FIELD_LABELS.getOrDefault(key, key);
    }

    public ExamTypeConfig get(String examCode) {
        if (examCode == null || examCode.isBlank()) {
            return null;
        }
        for (Map<String, Object> row : mapper.selectActive()) {
            if (examCode.equalsIgnoreCase(str(row.get("exam_code")))) {
                return toConfig(row);
            }
        }
        return null;
    }

    public ExamTypeConfig defaultFor(String goalType) {
        return switch (goalType == null ? "" : goalType) {
            case "POSTGRAD" -> get("POSTGRAD_DEFAULT");
            case "CIVIL" -> get("CIVIL_NATIONAL");
            case "CERT" -> get("CERT_TEACHER");
            default -> null;
        };
    }

    /** 由目标详情里的关键词确定具体考试（确定性规则，不调 LLM） */
    public String resolveExamCode(String goalType, String hintText) {
        String text = hintText == null ? "" : hintText;
        if ("POSTGRAD".equals(goalType)) {
            return "POSTGRAD_DEFAULT";
        }
        if ("CIVIL".equals(goalType)) {
            if (text.contains("选调")) {
                return "CIVIL_SELECTION";
            }
            if (text.contains("省考") || text.contains("省级")) {
                return "CIVIL_PROVINCIAL";
            }
            return "CIVIL_NATIONAL";
        }
        if ("CERT".equals(goalType)) {
            if (text.contains("六级") || text.contains("CET-6") || text.contains("CET6")) {
                return "CET_6";
            }
            if (text.contains("四级") || text.contains("CET-4") || text.contains("CET4")) {
                return "CET_4";
            }
            if (text.contains("普通话")) {
                return "PSC";
            }
            if (text.contains("计算机二级") || text.contains("NCRE")) {
                return "NCRE_2";
            }
            if (text.contains("软考") || text.contains("软件测评")) {
                return "SOFT_TESTER";
            }
            if (text.contains("法考") || text.contains("法律职业")) {
                return "LEGAL_EXAM";
            }
            return "CERT_TEACHER";
        }
        return null;
    }

    /** 常见科目提示（教资按学段映射；其余读配置） */
    public List<String> subjectSuggestion(ExamTypeConfig config, Map<String, String> fields) {
        if (config == null) {
            return List.of();
        }
        if ("CERT_TEACHER".equals(config.examCode())) {
            String stage = fields == null ? null : fields.get("stage");
            return TEACHER_STAGE_SUBJECTS.getOrDefault(stage == null ? "" : stage.trim(), List.of());
        }
        return config.subjectSuggestion() == null ? List.of() : config.subjectSuggestion();
    }

    public List<String> missingFields(ExamTypeConfig config, Map<String, String> fields) {
        if (config == null) {
            return List.of();
        }
        return config.requiredFields().stream()
                .filter(key -> {
                    String value = fields == null ? null : fields.get(key);
                    return value == null || value.isBlank();
                })
                .toList();
    }

    /**
     * 构造视图元数据（纯函数，不依赖 Spring）：
     * ChatViews.of(EXAM_PROFILE) 只读 slots 里的 _examView，避免静态工具类注入 Service。
     */
    public static Map<String, Object> viewPayload(ExamTypeConfig config,
                                                  Map<String, String> fields,
                                                  List<String> suggestions) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("examCode", config.examCode());
        payload.put("displayName", config.displayName());
        payload.put("notice", "资料未经官方核验，仅供参考，请以官方公告为准");
        List<Map<String, Object>> fieldViews = new java.util.ArrayList<>();
        for (String key : config.requiredFields()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", key);
            item.put("label", fieldLabel(key));
            item.put("value", fields == null ? "" : fields.getOrDefault(key, ""));
            fieldViews.add(item);
        }
        payload.put("fields", fieldViews);
        payload.put("subjectSuggestion", suggestions == null ? List.of() : suggestions);
        return payload;
    }

    private ExamTypeConfig toConfig(Map<String, Object> row) {
        return new ExamTypeConfig(
                str(row.get("target_type")),
                str(row.get("exam_code")),
                str(row.get("display_name")),
                jsonList(row.get("required_fields")),
                jsonList(row.get("optional_fields")),
                jsonList(row.get("subject_suggestion")),
                str(row.get("prompt_template_code")));
    }

    private List<String> jsonList(Object raw) {
        String text = str(raw);
        if (text == null || text.isBlank()) {
            return List.of();
        }
        try {
            return json.readValue(text, new TypeReference<List<String>>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }

    private static String str(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof byte[] bytes) {
            return new String(bytes);
        }
        return String.valueOf(value);
    }
}
```

### 2.6 `com/timeplanner/plan/chat/service/ExamProfileService.java`

```java
package com.timeplanner.plan.chat.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.timeplanner.plan.chat.dto.ExamProfile;
import com.timeplanner.plan.chat.dto.ExamSubject;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * exam_profile_json 的读写与科目投影。
 * 唯一投影写入点：acceptAll 之后由 ChatConfirmOps 把 acceptedNames 写进 slots.subjects。
 */
@Service
public class ExamProfileService {

    private static final int SUBJECT_MAX = 50;
    private static final int SUBJECT_COUNT_MAX = 12;
    private static final int FIELD_MAX = 128;

    private final ObjectMapper json;

    public ExamProfileService(ObjectMapper json) {
        this.json = json;
    }

    public ExamProfile read(String raw, String goalType) {
        if (raw == null || raw.isBlank()) {
            return ExamProfile.empty(goalType);
        }
        try {
            ExamProfile profile = json.readValue(raw, ExamProfile.class);
            if (profile == null) {
                return ExamProfile.empty(goalType);
            }
            if (profile.getGoalType() == null) {
                profile.setGoalType(goalType);
            }
            if (profile.getFields() == null) {
                profile.setFields(new LinkedHashMap<>());
            }
            if (profile.getSubjects() == null) {
                profile.setSubjects(new ArrayList<>());
            }
            return profile;
        } catch (Exception e) {
            // 坏 JSON 不阻断会话：按空档案重新收集
            return ExamProfile.empty(goalType);
        }
    }

    public String write(ExamProfile profile) {
        try {
            profile.setSchema(1);
            return json.writeValueAsString(profile);
        } catch (Exception e) {
            throw new IllegalStateException("考试档案序列化失败", e);
        }
    }

    /** 批量写字段：空值忽略，超长截断 */
    public ExamProfile withFields(ExamProfile profile, Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            return profile;
        }
        for (Map.Entry<String, String> entry : values.entrySet()) {
            String key = entry.getKey() == null ? "" : entry.getKey().trim();
            String value = entry.getValue() == null ? "" : entry.getValue().trim();
            if (key.isEmpty() || value.isEmpty()) {
                continue;
            }
            profile.getFields().put(key, cut(value, FIELD_MAX));
        }
        return profile;
    }

    /** 写入科目候选（accepted=false），来源固定 USER_MANUAL */
    public ExamProfile withSubjects(ExamProfile profile, List<String> names) {
        List<String> normalized = normalize(names);
        List<ExamSubject> subjects = new ArrayList<>();
        for (String name : normalized) {
            subjects.add(ExamSubject.manual(name));
        }
        profile.setSubjects(subjects);
        profile.setSourceSummary("用户手动填写");
        return profile;
    }

    public ExamProfile acceptAll(ExamProfile profile) {
        if (profile.getSubjects() != null) {
            for (ExamSubject subject : profile.getSubjects()) {
                if (subject != null) {
                    subject.setAccepted(true);
                }
            }
        }
        return profile;
    }

    public ExamProfile clearSubjects(ExamProfile profile) {
        profile.setSubjects(new ArrayList<>());
        return profile;
    }

    /** 用户文本 → 科目名：支持换行、竖线、顿号、逗号、分号、斜杠分隔 */
    public List<String> parseSubjectNames(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String[] tokens = text.split("[\\n\\r｜|、,，;；/]+");
        List<String> raw = new ArrayList<>();
        for (String token : tokens) {
            raw.add(token);
        }
        return normalize(raw);
    }

    private List<String> normalize(List<String> names) {
        if (names == null) {
            return List.of();
        }
        LinkedHashSet<String> set = new LinkedHashSet<>();
        for (String name : names) {
            String value = name == null ? "" : name.trim();
            if (value.isEmpty()) {
                continue;
            }
            set.add(cut(value, SUBJECT_MAX));
            if (set.size() >= SUBJECT_COUNT_MAX) {
                break;
            }
        }
        return new ArrayList<>(set);
    }

    private static String cut(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
```

### 2.7 `com/timeplanner/plan/chat/service/GoalTypeSuggestService.java`

```java
package com.timeplanner.plan.chat.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.timeplanner.plan.chat.enums.GoalType;
import com.timeplanner.plan.chat.llm.ChatLlmService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 自由文本分类 fallback：仅在关键词未命中 / 否定 / 并列时调用。
 * 返回候选，绝不直接落库；用户点选后才由 SET_GOAL_TYPE 写入。
 */
@Service
public class GoalTypeSuggestService {

    public record Candidate(String goalType, String label, double confidence, String reason) {
    }

    /** attempted=false 表示未调用模型（开关关闭），不参与降级 streak */
    public record SuggestResult(List<Candidate> candidates, boolean attempted) {
    }

    private final ChatLlmService llm;

    public GoalTypeSuggestService(ChatLlmService llm) {
        this.llm = llm;
    }

    public SuggestResult suggest(Long userId, String userText) {
        if (!llm.enabled()) {
            return new SuggestResult(List.of(), false);
        }
        JsonNode node = llm.callTemplate(
                ChatLlmService.CODE_GOAL_TYPE_SUGGEST,
                ChatLlmService.SCENE_INFER,
                userId,
                Map.of("userText", userText == null ? "" : userText));
        return new SuggestResult(parse(node), true);
    }

    private List<Candidate> parse(JsonNode node) {
        if (node == null) {
            return List.of();
        }
        List<Candidate> out = new ArrayList<>();
        JsonNode array = node.path("candidates");
        if (!array.isArray()) {
            return out;
        }
        for (JsonNode item : array) {
            GoalType type = GoalType.parseOrNull(item.path("goalType").asText(""));
            if (type == null || !type.isNewChoice()) {
                continue;
            }
            double confidence = item.path("confidence").asDouble(0);
            if (confidence < 0 || confidence > 1) {
                confidence = 0;
            }
            out.add(new Candidate(type.code(), type.label(), confidence,
                    item.path("reason").asText("")));
            if (out.size() >= 3) {
                break;
            }
        }
        return out;
    }
}
```

### 2.8 `com/timeplanner/plan/chat/stage/handler/ExamProfileHandler.java`

```java
package com.timeplanner.plan.chat.stage.handler;

import com.timeplanner.plan.chat.ChatSlotCodec;
import com.timeplanner.plan.chat.dto.ExamProfile;
import com.timeplanner.plan.chat.service.ExamProfileService;
import com.timeplanner.plan.chat.service.ExamTypeService;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageHandler;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * EXAM_PROFILE：按目标类型收集考试信息。
 * R1 口径：
 * - 字段：确定性必填校验（exam_type_config.required_fields），缺失就追问；
 * - 科目：用户手动输入（文本或卡片提交），accepted=false；
 * - 只写 exam_profile_json，不触发生成、不写缓存。
 */
@Component
public class ExamProfileHandler implements StageHandler {

    private final ExamTypeService examTypes;
    private final ExamProfileService profiles;

    public ExamProfileHandler(ExamTypeService examTypes, ExamProfileService profiles) {
        this.examTypes = examTypes;
        this.profiles = profiles;
    }

    @Override
    public ChatStage stage() {
        return ChatStage.EXAM_PROFILE;
    }

    @Override
    public void handle(Turn turn) {
        String goalType = ChatSlotCodec.goalType(turn.slots());
        ExamProfile profile = profiles.read(turn.examProfileJson(), goalType);

        String hint = (ChatSlotCodec.goalDetail(turn.slots()) == null ? "" : ChatSlotCodec.goalDetail(turn.slots()))
                + " " + (ChatSlotCodec.title(turn.slots()) == null ? "" : ChatSlotCodec.title(turn.slots()));
        String examCode = examTypes.resolveExamCode(goalType, hint);
        ExamTypeService.ExamTypeConfig config = examTypes.get(examCode);
        if (config == null) {
            turn.say(StageTexts.EXAM_PROFILE_UNSUPPORTED);
            return;
        }
        profile.getFields().putIfAbsent("examCode", config.examCode());

        List<String> missing = examTypes.missingFields(config, profile.getFields());
        if (!missing.isEmpty()) {
            touch(turn, config, profile);
            turn.say(StageTexts.examProfileAsk(missing));
            return;
        }

        if (!profile.hasSubjects()) {
            if (turn.hasText()) {
                List<String> names = profiles.parseSubjectNames(turn.text());
                if (!names.isEmpty()) {
                    profiles.withSubjects(profile, names);
                    touch(turn, config, profile);
                    turn.say(StageTexts.examProfileConfirm(String.join(" / ", names)));
                    return;
                }
            }
            touch(turn, config, profile);
            turn.say(StageTexts.EXAM_PROFILE_SUBJECTS_ASK);
            return;
        }

        touch(turn, config, profile);
        turn.say(StageTexts.examProfileConfirm(String.join(" / ", profileNames(profile))));
    }

    /** 写档案 + 写视图元数据：ChatViews 只读 slots 里的 _examView，不依赖 Spring 服务 */
    private void touch(Turn turn, ExamTypeService.ExamTypeConfig config, ExamProfile profile) {
        turn.setExamProfileJson(profiles.write(profile));
        ChatSlotCodec.putExamView(turn.slots(), ExamTypeService.viewPayload(
                config, profile.getFields(), examTypes.subjectSuggestion(config, profile.getFields())));
    }


    private static List<String> profileNames(ExamProfile profile) {
        return profile.getSubjects() == null ? List.of()
                : profile.getSubjects().stream()
                .filter(java.util.Objects::nonNull)
                .map(com.timeplanner.plan.chat.dto.ExamSubject::getName)
                .filter(name -> name != null && !name.isBlank())
                .toList();
    }
}
```

---

## 3. C3 · 修改 Java（按文件给出"替换哪里 + 粘贴什么"）

### 3.0 先做 5 个"持久化必要接入点"（清单漏算）

#### 3.0.1 `PlanChatSession.java`：加字段

在 `private String slots;` 之后加：

```java
    /** JSON：EXAM_PROFILE 收集结果（字段 + 科目接纳状态） */
    private String examProfileJson;
```

#### 3.0.2 `PlanChatSessionMapper.java`：加带档案的 CAS

保留原 `casUpdate` 不动（close/generate 仍用它，不覆盖档案），新增：

```java
    /**
     * 带 exam_profile_json 的乐观锁提交：对话轮次用这一个。
     * close/generate 仍走原 casUpdate —— UPDATE 不列该列，档案保持不变。
     */
    @Update("""
            UPDATE plan_chat_session
               SET stage = #{stage},
                   slots = #{slots},
                   exam_profile_json = #{examProfileJson},
                   plan_id = #{planId},
                   status = #{status},
                   degraded = #{degraded},
                   degrade_streak = #{degradeStreak},
                   msg_count = #{msgCount},
                   version = version + 1
             WHERE id = #{id} AND version = #{version}
            """)
    int casUpdateWithProfile(@Param("id") Long id,
                             @Param("version") Integer version,
                             @Param("stage") String stage,
                             @Param("slots") String slots,
                             @Param("examProfileJson") String examProfileJson,
                             @Param("planId") Long planId,
                             @Param("status") String status,
                             @Param("degraded") Integer degraded,
                             @Param("degradeStreak") Integer degradeStreak,
                             @Param("msgCount") Integer msgCount);
```

#### 3.0.3 `Turn.java`：承载档案

字段区加：

```java
    /** exam_profile_json 的当前值；处理器可改写，ChatCommitService 统一提交 */
    private String examProfileJson;
```

构造器里（`this.stage = ...` 之后）加：

```java
        this.examProfileJson = session.getExamProfileJson();
```

读取/写入区加：

```java
    public String examProfileJson() {
        return examProfileJson;
    }

    public void setExamProfileJson(String examProfileJson) {
        this.examProfileJson = examProfileJson;
    }
```

#### 3.0.4 `ChatCommitService.java`：提交档案

把 `sessionMapper.casUpdate(...)` 整段替换为：

```java
        int rows = sessionMapper.casUpdateWithProfile(
                current.getId(),
                current.getVersion(),
                turn.stage().name(),
                ChatSlotCodec.toJson(turn.slots()),
                turn.examProfileJson(),
                current.getPlanId(),
                current.getStatus(),
                turn.degraded(),
                turn.degradeStreak(),
                msgCount);
```

#### 3.0.5 `PlanChatService.java`：快照把档案交给视图

`snapshot()` 中这一行：

```java
        vo.setView(ChatViews.of(ChatStage.from(session.getStage())));
```

替换为：

```java
        vo.setView(ChatViews.of(ChatStage.from(session.getStage()), slots, session.getExamProfileJson()));
```

> 其余 `casUpdate` 调用（`close`、`PlanChatGenerateService`）不动；它们不写 `exam_profile_json`，档案自然保留。

---

### 3.1 `ChatStage.java`：加枚举值

```java
    IDLE,
    GOAL_TYPE,
    GOAL_DETAIL,
    SUBJECT_INFER,
    EXAM_PROFILE,      // 新增：目标大类 → 具体考试 → 考试信息
    SUBJECT_CONFIRM,
    DEADLINE,
    HABIT,
    ASSESS,
    MATERIAL,
    SUMMARY_CONFIRM,
    GENERATING;
```

### 3.2 `PlanChatStateMachine.java`：改两行 FORWARD

把这两行：

```java
        FORWARD.put(ChatStage.GOAL_DETAIL, EnumSet.of(ChatStage.SUBJECT_INFER, ChatStage.SUBJECT_CONFIRM));
```

替换为：

```java
        FORWARD.put(ChatStage.GOAL_DETAIL,
                EnumSet.of(ChatStage.EXAM_PROFILE, ChatStage.SUBJECT_INFER, ChatStage.SUBJECT_CONFIRM));
        FORWARD.put(ChatStage.EXAM_PROFILE, EnumSet.of(ChatStage.SUBJECT_CONFIRM));
```

> `SUBJECT_INFER` 保留：旧会话自愈仍可用；新链路不再主动进入。
> `SUMMARY_CONFIRM → 任意非 GENERATING` 的既有回跳规则不改，EXAM_PROFILE 编辑因此天然可达。

### 3.3 `GoalTypeHandler.java`：整类替换

```java
package com.timeplanner.plan.chat.stage.handler;

import com.timeplanner.plan.chat.ChatSlotCodec;
import com.timeplanner.plan.chat.service.GoalTypeSuggestService;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageHandler;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * GOAL_TYPE：四类关键词规则 + 否定/并列升级 + 自由文本 fallback。
 * 红线：
 * 1. 关键词命中不直接落库，先给识别确认卡；
 * 2. 否定句 / 并列多目标 → 不用规则裁决，升级 LLM 候选；
 * 3. 用户点卡片（SET_GOAL_TYPE）才是权威输入。
 */
@Component
public class GoalTypeHandler implements StageHandler {

    public record Rule(Pattern pattern, String code, String label) {
    }

    private static final List<Rule> RULES = List.of(
            new Rule(Pattern.compile("考研|读研|保研|硕士|专升本|升学"), "POSTGRAD", "考研"),
            new Rule(Pattern.compile("考公|公务员|事业单位|选调|国考|省考|考编"), "CIVIL", "考公"),
            new Rule(Pattern.compile("教资|教师资格|四六级|普通话|计算机二级|软考|软件测评|法考|CPA|CFA"), "CERT", "资格证书"),
            new Rule(Pattern.compile("技能|吉他|钢琴|编程|健身|写作|口语|摄影|绘画"), "OTHER", "其他学习目标")
    );

    /** 命中关键词但句中出现否定词 → 规则不可信 */
    private static final Pattern NEGATION = Pattern.compile("不|别|除了|放弃|不是");

    private final GoalTypeSuggestService suggestService;

    public GoalTypeHandler(GoalTypeSuggestService suggestService) {
        this.suggestService = suggestService;
    }

    @Override
    public ChatStage stage() {
        return ChatStage.GOAL_TYPE;
    }

    @Override
    public void handle(Turn turn) {
        String text = turn.text() == null ? "" : turn.text().trim();
        if (text.isEmpty()) {
            turn.say(StageTexts.GOAL_TYPE_RETRY);
            return;
        }

        List<Rule> hits = matches(text);
        boolean negated = NEGATION.matcher(text).find();

        // 纯肯定且只命中一类：给识别确认卡，不落库
        if (hits.size() == 1 && !negated) {
            Rule hit = hits.get(0);
            ChatSlotCodec.setGoalSuggest(turn.slots(), List.of(ruleCandidate(hit)));
            turn.say(StageTexts.goalTypeRecognized(hit.label()), hit.label());
            return;
        }

        // 未命中 / 否定 / 并列：升级 LLM 候选（受轮次上限约束）
        GoalTypeSuggestService.SuggestResult result = turn.llmAllowed()
                ? suggestService.suggest(turn.userId(), text)
                : new GoalTypeSuggestService.SuggestResult(List.of(), false);
        if (result.attempted()) {
            turn.markLlm(!result.candidates().isEmpty());
        }
        if (result.candidates().isEmpty()) {
            ChatSlotCodec.clearGoalSuggest(turn.slots());
            turn.say(StageTexts.GOAL_TYPE_RETRY);
            return;
        }
        List<Map<String, Object>> candidates = new ArrayList<>();
        for (GoalTypeSuggestService.Candidate candidate : result.candidates()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("goalType", candidate.goalType());
            item.put("label", candidate.label());
            item.put("confidence", candidate.confidence());
            item.put("reason", candidate.reason());
            candidates.add(item);
        }
        ChatSlotCodec.setGoalSuggest(turn.slots(), candidates);
        turn.say(StageTexts.GOAL_TYPE_SUGGEST_HINT);
    }

    /** 保留给单测：首个命中规则（不落库） */
    public static Rule match(String text) {
        List<Rule> hits = matches(text);
        return hits.isEmpty() ? null : hits.get(0);
    }

    /** 全部命中规则，按 code 去重（用于并列判断） */
    public static List<Rule> matches(String text) {
        List<Rule> hits = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return hits;
        }
        LinkedHashSet<String> codes = new LinkedHashSet<>();
        for (Rule rule : RULES) {
            if (rule.pattern().matcher(text).find() && codes.add(rule.code())) {
                hits.add(rule);
            }
        }
        return hits;
    }

    private static Map<String, Object> ruleCandidate(Rule rule) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("goalType", rule.code());
        item.put("label", rule.label());
        item.put("confidence", 1.0);
        item.put("reason", "关键词命中");
        return item;
    }
}
```

### 3.4 `GoalDetailHandler.java`：加目标类型分流 + 换 V2 抽取 + 初始化考试信息视图

**改动 A**：把 `llm.extractGoalDetail(...)` 换成 V2：

```java
            GoalDetailExtraction r = llm.extractGoalDetailV2(turn.userId(), ChatSlotCodec.goalType(turn.slots()), text);
```

**改动 B**：构造器改为注入三个依赖（原来只注入 `ChatLlmService`）：

```java
    private final ChatLlmService llm;
    private final ExamTypeService examTypes;
    private final ExamProfileService profiles;

    public GoalDetailHandler(ChatLlmService llm,
                             ExamTypeService examTypes,
                             ExamProfileService profiles) {
        this.llm = llm;
        this.examTypes = examTypes;
        this.profiles = profiles;
    }
```

**改动 C**：把方法末尾的 `inferSubjects(turn, detail);` 替换为：

```java
        String goalType = ChatSlotCodec.goalType(turn.slots());
        GoalType type = GoalType.parseOrNull(goalType);
        if (type != null && type.isExamBranch()) {
            // 考试类：学科目交给 EXAM_PROFILE；这里先初始化字段视图，避免首帧空白
            String examCode = examTypes.resolveExamCode(
                    type.code(), detail + " " + ChatSlotCodec.title(turn.slots()));
            ExamTypeService.ExamTypeConfig config = examTypes.get(examCode);
            if (config != null) {
                ExamProfile profile = profiles.read(turn.examProfileJson(), type.code());
                profile.getFields().putIfAbsent("examCode", config.examCode());
                turn.setExamProfileJson(profiles.write(profile));
                ChatSlotCodec.putExamView(turn.slots(), ExamTypeService.viewPayload(
                        config, profile.getFields(), examTypes.subjectSuggestion(config, profile.getFields())));
            }
            turn.stage(ChatStage.EXAM_PROFILE);
            turn.say(StageTexts.examProfileAskInitial(type.label()));
            return;
        }
        inferSubjects(turn, detail);
```

**改动 D**：补 import：

```java
import com.timeplanner.plan.chat.enums.GoalType;
import com.timeplanner.plan.chat.dto.ExamProfile;
import com.timeplanner.plan.chat.service.ExamProfileService;
import com.timeplanner.plan.chat.service.ExamTypeService;
```

> `OTHER`（以及旧值 `SKILL`、未知值）继续走原 `inferSubjects` 路径，行为不变。
> `GoalDetailHandler` 构造器参数变了：仓库里若有单测直接 `new GoalDetailHandler(llm)`，需要补两个参数（可用 `mock(ExamTypeService.class)` / `mock(ExamProfileService.class)`）。

### 3.5 `AssessHandler.java`：只加"跳过"分支

在 `handle()` 最前面加：

```java
        if (isSkip(text)) {
            // overall 保持 null：不伪装成用户自评零基础
            ChatSlotCodec.putBaseLevelSkipped(turn.slots(), true);
            turn.stage(ChatStage.MATERIAL);
            turn.say(StageTexts.ASSESS_SKIPPED);
            return;
        }
```

类内新增：

```java
    public static boolean isSkip(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        return text.matches(".*(不确定|不清楚|不知道|跳过|先不填|skip).*");
    }
```

> R1 不做 `bySubject` / `weakness` / `passedExams` / `CHAT_ASSESS_PARSED`，这些留 R3（见 R1 清单 §0）。

### 3.6 `ChatSlotCodec.java`：槽位与校验改造

**① 常量**（放在现有常量区）：

```java
    public static final String BASE_LEVEL_SKIPPED = "baseLevelSkipped";
    public static final String K_GOAL_SUGGEST = "_goalTypeSuggest";
    public static final String K_EXAM_VIEW = "_examView";
    /** 投影不一致的合成缺失项（不是真实槽位） */
    public static final String EXAM_PROJECTION = "EXAM_PROJECTION";
```

**② `FIELD_NAMES`** 增加两项（`Map.of` 已有 8 对，加到 10 对正好是上限，不要再加）。
注意把原最后一行 `MATERIAL, "教材目录");` 的 `);` 改成 `,`：

```java
            BASE_LEVEL_SKIPPED, "基础水平（已跳过）",
            EXAM_PROJECTION, "科目确认");
```

**③ `ALLOWED`** 增加：

```java
            // 原最后一项 K_RETURN_SUMMARY); 改成 K_RETURN_SUMMARY,
            BASE_LEVEL_SKIPPED, K_GOAL_SUGGEST, K_EXAM_VIEW);
```

**④ `parse` 分支**：把原 `case GOAL_TYPE` 替换为：

```java
                case GOAL_TYPE -> {
                    GoalType type = GoalType.parseOrNull(String.valueOf(v));
                    if (type != null) {
                        slots.put(GOAL_TYPE, type.code());
                    }
                }
```

在 `case BASE_LEVEL` 之前/之后新增：

```java
                case BASE_LEVEL_SKIPPED -> {
                    if (Boolean.TRUE.equals(v) || "true".equalsIgnoreCase(String.valueOf(v))) {
                        slots.put(BASE_LEVEL_SKIPPED, true);
                    }
                }
                case K_GOAL_SUGGEST -> {
                    List<Map<String, Object>> list = sanitizeGoalSuggest(v);
                    if (!list.isEmpty()) {
                        slots.put(K_GOAL_SUGGEST, list);
                    }
                }
                case K_EXAM_VIEW -> {
                    if (v instanceof Map<?, ?> map) {
                        slots.put(K_EXAM_VIEW, map);
                    }
                }
```

**⑤ `publicView`** 增加两行：

```java
        out.remove(K_GOAL_SUGGEST);
        out.remove(K_EXAM_VIEW);
```

**⑥ `goalTypeLabel`** 替换为：

```java
    public static String goalTypeLabel(Map<String, Object> slots) {
        String label = str(slots, GOAL_TYPE_LABEL);
        if (label != null && !label.isBlank()) {
            return label;
        }
        GoalType type = GoalType.parseOrNull(goalType(slots));
        return type == null ? "其他学习目标" : type.label();
    }
```

**⑦ `putGoalType`** 替换为（删掉"非 SKILL 即 EXAM"静默归一）：

```java
    public static void putGoalType(Map<String, Object> slots, String code, String label) {
        GoalType type = GoalType.parse(code);
        slots.put(GOAL_TYPE, type.code());
        slots.put(GOAL_TYPE_LABEL, cut(label == null || label.isBlank() ? type.label() : label, 20));
    }
```

**⑧ `putBaseLevel`** 替换为（选了真实档位就清掉跳过标记），并新增：

```java
    public static void putBaseLevel(Map<String, Object> slots, String level) {
        slots.put(BASE_LEVEL, level);
        slots.remove(BASE_LEVEL_SKIPPED);
    }

    public static void putBaseLevelSkipped(Map<String, Object> slots, boolean skipped) {
        if (skipped) {
            slots.remove(BASE_LEVEL);
            slots.put(BASE_LEVEL_SKIPPED, true);
        } else {
            slots.remove(BASE_LEVEL_SKIPPED);
        }
    }

    public static void clearSubjects(Map<String, Object> slots) {
        slots.remove(SUBJECTS);
    }

    public static void setGoalSuggest(Map<String, Object> slots, List<Map<String, Object>> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            slots.remove(K_GOAL_SUGGEST);
            return;
        }
        slots.put(K_GOAL_SUGGEST, candidates);
    }

    public static void clearGoalSuggest(Map<String, Object> slots) {
        slots.remove(K_GOAL_SUGGEST);
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> goalSuggest(Map<String, Object> slots) {
        Object raw = slots.get(K_GOAL_SUGGEST);
        return raw instanceof List<?> list ? (List<Map<String, Object>>) list : List.of();
    }

    public static void putExamView(Map<String, Object> slots, Map<String, Object> payload) {
        slots.put(K_EXAM_VIEW, payload);
    }

    public static void clearExamView(Map<String, Object> slots) {
        slots.remove(K_EXAM_VIEW);
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> examView(Map<String, Object> slots) {
        Object raw = slots.get(K_EXAM_VIEW);
        return raw instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
    }
```

**⑨ 必填校验**：把原 `validateRequiredSlots` 替换为下面两个方法 + 投影校验：

```java
    public static List<String> validateRequiredSlots(Map<String, Object> slots) {
        return validateRequiredSlots(slots, null);
    }

    /** 新增重载：带上 exam_profile_json 做投影一致性校验（§3.5） */
    public static List<String> validateRequiredSlots(Map<String, Object> slots, String examProfileJson) {
        List<String> missing = new ArrayList<>();
        for (String key : REQUIRED) {
            if (BASE_LEVEL.equals(key) && Boolean.TRUE.equals(slots.get(BASE_LEVEL_SKIPPED))) {
                continue;
            }
            if (!hasSlot(slots, key)) {
                missing.add(key);
            }
        }
        if (projectionMismatch(slots, examProfileJson)) {
            missing.add(EXAM_PROJECTION);
        }
        return missing;
    }

    /** 已确认科目与投影不一致 → 拦截 */
    private static boolean projectionMismatch(Map<String, Object> slots, String examProfileJson) {
        List<String> accepted = acceptedNames(examProfileJson);
        if (accepted.isEmpty()) {
            return false;   // 还没确认过科目：不校验（旧会话/未进 EXAM_PROFILE 的会话不受影响）
        }
        return !accepted.equals(subjects(slots));
    }

    private static List<String> acceptedNames(String examProfileJson) {
        if (examProfileJson == null || examProfileJson.isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = MAPPER.readTree(examProfileJson);
            JsonNode subjects = root.path("subjects");
            List<String> names = new ArrayList<>();
            if (subjects.isArray()) {
                for (JsonNode item : subjects) {
                    if (item.path("accepted").asBoolean(false)) {
                        String name = item.path("name").asText("");
                        if (!name.isBlank()) {
                            names.add(name);
                        }
                    }
                }
            }
            return names;
        } catch (Exception e) {
            return List.of();
        }
    }

    private static List<Map<String, Object>> sanitizeGoalSuggest(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            GoalType type = GoalType.parseOrNull(map.get("goalType") == null
                    ? null : String.valueOf(map.get("goalType")));
            if (type == null || !type.isNewChoice()) {
                continue;
            }
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("goalType", type.code());
            one.put("label", cut(String.valueOf(map.getOrDefault("label", type.label())), 20));
            double confidence = map.get("confidence") instanceof Number n ? n.doubleValue() : 0;
            one.put("confidence", Math.max(0, Math.min(1, confidence)));
            one.put("reason", cut(String.valueOf(map.getOrDefault("reason", "")), 80));
            out.add(one);
            if (out.size() >= 3) {
                break;
            }
        }
        return out;
    }
```

**⑩ 补 import**：

```java
import com.fasterxml.jackson.databind.JsonNode;
import com.timeplanner.plan.chat.enums.GoalType;
```

### 3.7 `ChatConfirmOps.java`：静态工具 → Spring Service（整类替换）

> 原因：新增操作要用 `ExamProfileService` / `ExamTypeService`，静态工具类拿不到 Bean。
> 同步改 `PlanChatService`：构造器注入 `ChatConfirmOps`，调用处 `ChatConfirmOps.apply(...)` → `confirmOps.apply(...)`。

```java
package com.timeplanner.plan.chat;

import com.timeplanner.plan.chat.dto.ChatPendingConfirm;
import com.timeplanner.plan.chat.dto.ExamProfile;
import com.timeplanner.plan.chat.enums.GoalType;
import com.timeplanner.plan.chat.service.ExamProfileService;
import com.timeplanner.plan.chat.service.ExamTypeService;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 确定性控件提交（POST confirm）：零 LLM，全部规则校验；每个 op 都是赋值而非累加 */
@Service
public class ChatConfirmOps {

    private final ExamTypeService examTypes;
    private final ExamProfileService profiles;

    public ChatConfirmOps(ExamTypeService examTypes, ExamProfileService profiles) {
        this.examTypes = examTypes;
        this.profiles = profiles;
    }

    public void apply(Turn turn, String opKind, Map<String, Object> payload) {
        Map<String, Object> body = payload == null ? Map.of() : payload;
        switch (opKind) {
            case "SET_GOAL_TYPE" -> setGoalType(turn, body);
            case "SET_SUBJECTS" -> setSubjects(turn, body);
            case "ACCEPT_DEADLINE" -> acceptDeadline(turn);
            case "SET_DEADLINE" -> setDeadline(turn, body);
            case "SET_HOURS" -> setHours(turn, body);
            case "SET_BASE_LEVEL" -> setBaseLevel(turn, body);
            case "SKIP_BASE_LEVEL" -> skipBaseLevel(turn);
            case "SET_MATERIAL" -> setMaterial(turn, body, false);
            case "SKIP_MATERIAL" -> setMaterial(turn, body, true);
            case "SET_EXAM_FIELDS" -> setExamFields(turn, body);
            case "ACCEPT_EXAM_SUBJECTS" -> acceptExamSubjects(turn);
            case "EDIT_EXAM_SUBJECTS" -> editExamSubjects(turn, false);
            case "REJECT_EXAM_SUBJECTS" -> editExamSubjects(turn, true);
            case "GOTO_SLOT" -> gotoSlot(turn, body);
            default -> throw new ChatApiException(400, "未支持的操作：" + opKind);
        }
    }

    /* ------------------------------ 目标类型 ------------------------------ */

    private void setGoalType(Turn turn, Map<String, Object> body) {
        GoalType type = GoalType.parse(str(body, "goalType"));
        if (!type.isNewChoice()) {
            throw new ChatApiException(400, "请选择更精确的分类（考研 / 考公 / 资格证书 / 其他）");
        }
        String label = str(body, "goalTypeLabel");
        ChatSlotCodec.putGoalType(turn.slots(), type.code(),
                label == null || label.isBlank() ? type.label() : label);
        ChatSlotCodec.clearGoalSuggest(turn.slots());
        // 目标类型变了：旧考试档案作废，避免 examCode 串味
        turn.setExamProfileJson(null);
        ChatSlotCodec.clearExamView(turn.slots());

        String shown = ChatSlotCodec.goalTypeLabel(turn.slots());
        turn.stage(ChatStage.GOAL_DETAIL);
        turn.say(turn.editing() ? StageTexts.goalTypeUpdated(shown) : StageTexts.goalTypeOk(shown), shown);
    }

    /* ------------------------------ 科目 / 日期 / 投入 / 基础 ------------------------------ */

    private void setSubjects(Turn turn, Map<String, Object> body) {
        List<String> raw = new ArrayList<>();
        if (body.get("subjects") instanceof List<?> list) {
            for (Object o : list) {
                if (o != null) {
                    raw.add(String.valueOf(o));
                }
            }
        }
        if (!ChatSlotCodec.putSubjects(turn.slots(), raw)) {
            throw new ChatApiException(400, "至少保留 1 个科目");
        }
        String joined = String.join(" / ", ChatSlotCodec.subjects(turn.slots()));
        turn.stage(ChatStage.DEADLINE);
        turn.say(turn.editing() ? StageTexts.subjectUpdated(joined) : StageTexts.subjectOk(joined), joined);
    }

    private void acceptDeadline(Turn turn) {
        ChatPendingConfirm pending = ChatSlotCodec.pending(turn.slots());
        if (pending == null || pending.getValue() == null) {
            throw new ChatApiException(400, "没有待确认的日期");
        }
        LocalDate date = ChatSlotCodec.parseIso(pending.getValue());
        if (date == null || !date.isAfter(turn.today())) {
            ChatSlotCodec.clearPending(turn.slots());
            throw new ChatApiException(400, "日期已过期，请重新给一个日期");
        }
        ChatSlotCodec.putDeadline(turn.slots(), date);
        ChatSlotCodec.clearPending(turn.slots());
        String display = ChatDateParser.formatCn(date);
        turn.stage(ChatStage.HABIT);
        turn.say(turn.editing() ? StageTexts.deadlineUpdated(display) : StageTexts.deadlineOk(display), display);
    }

    private void setDeadline(Turn turn, Map<String, Object> body) {
        String raw = str(body, "deadline");
        LocalDate date = ChatSlotCodec.parseIso(raw);
        if (date == null) {
            throw new ChatApiException(400, "日期格式不正确（yyyy-MM-dd）");
        }
        if (!date.isAfter(turn.today())) {
            throw new ChatApiException(400, "日期必须晚于今天");
        }
        ChatSlotCodec.putDeadline(turn.slots(), date);
        ChatSlotCodec.clearPending(turn.slots());
        String display = ChatDateParser.formatCn(date);
        turn.stage(ChatStage.HABIT);
        turn.say(turn.editing() ? StageTexts.deadlineUpdated(display) : StageTexts.deadlineOk(display), display);
    }

    private void setHours(Turn turn, Map<String, Object> body) {
        BigDecimal hours = decimal(body.get("weeklyHours"));
        if (hours == null) {
            throw new ChatApiException(400, "请填写每周投入小时数");
        }
        if (!ChatSlotCodec.validHours(hours)) {
            throw new ChatApiException(400, "每周投入需在 0.5~70 小时之间");
        }
        ChatSlotCodec.putWeeklyHours(turn.slots(), hours);
        String shown = ChatSlotCodec.hoursText(hours);
        turn.stage(ChatStage.ASSESS);
        turn.say(turn.editing() ? StageTexts.hoursUpdated(shown) : StageTexts.hoursOk(shown), shown);
    }

    private void setBaseLevel(Turn turn, Map<String, Object> body) {
        String level = str(body, "baseLevel");
        if (level == null || !ChatSlotCodec.baseLevelLabels().containsKey(level)) {
            throw new ChatApiException(400, "基础水平取值不正确");
        }
        ChatSlotCodec.putBaseLevel(turn.slots(), level);
        String label = ChatSlotCodec.baseLevelLabel(level);
        turn.stage(ChatStage.MATERIAL);
        turn.say(turn.editing() ? StageTexts.assessUpdated(label) : StageTexts.assessOk(label), label);
    }

    private void skipBaseLevel(Turn turn) {
        ChatSlotCodec.putBaseLevelSkipped(turn.slots(), true);
        turn.stage(ChatStage.MATERIAL);
        turn.say(StageTexts.ASSESS_SKIPPED);
    }

    private void setMaterial(Turn turn, Map<String, Object> body, boolean skip) {
        if (skip) {
            ChatSlotCodec.putMaterial(turn.slots(), "");
        } else {
            String text = str(body, "referenceMaterial");
            if (text == null || text.isBlank()) {
                throw new ChatApiException(400, "内容不能为空（可选择跳过）");
            }
            if (text.length() > ChatSlotCodec.MATERIAL_MAX) {
                throw new ChatApiException(400, "教材目录最多 5000 字");
            }
            ChatSlotCodec.putMaterial(turn.slots(), text);
        }
        turn.stage(ChatStage.SUMMARY_CONFIRM);
        List<String> missing = ChatSlotCodec.validateRequiredSlots(turn.slots(), turn.examProfileJson());
        String head = skip ? StageTexts.MATERIAL_SKIP
                : StageTexts.materialOk(ChatSlotCodec.material(turn.slots()) == null
                ? 0 : ChatSlotCodec.material(turn.slots()).length());
        turn.say(head + "\n" + StageTexts.summaryPrompt(ChatSlotCodec.missingText(missing)));
    }

    /* ------------------------------ EXAM_PROFILE ------------------------------ */

    private void setExamFields(Turn turn, Map<String, Object> body) {
        requireStage(turn, ChatStage.EXAM_PROFILE);
        Map<String, String> values = new LinkedHashMap<>();
        if (body.get("fields") instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    values.put(String.valueOf(entry.getKey()), String.valueOf(entry.getValue()));
                }
            }
        }
        if (values.isEmpty()) {
            throw new ChatApiException(400, "请至少填写一个字段");
        }
        ExamProfile profile = profiles.read(turn.examProfileJson(), ChatSlotCodec.goalType(turn.slots()));
        profiles.withFields(profile, values);

        ExamTypeService.ExamTypeConfig config = configOf(turn, profile);
        if (config == null) {
            throw new ChatApiException(400, "考试类型未配置，请重新选择目标类型");
        }
        profile.getFields().putIfAbsent("examCode", config.examCode());
        turn.setExamProfileJson(profiles.write(profile));
        ChatSlotCodec.putExamView(turn.slots(), ExamTypeService.viewPayload(
                config, profile.getFields(), examTypes.subjectSuggestion(config, profile.getFields())));

        turn.stage(ChatStage.EXAM_PROFILE);
        List<String> missing = examTypes.missingFields(config, profile.getFields());
        turn.say(missing.isEmpty()
                ? StageTexts.EXAM_PROFILE_SUBJECTS_ASK
                : StageTexts.examProfileAsk(missing));
    }

    private void acceptExamSubjects(Turn turn) {
        requireStage(turn, ChatStage.EXAM_PROFILE);
        ExamProfile profile = profiles.read(turn.examProfileJson(), ChatSlotCodec.goalType(turn.slots()));
        if (subjectNames(profile).isEmpty()) {
            throw new ChatApiException(400, "还没有可确认的科目，请先输入科目");
        }
        profiles.acceptAll(profile);
        turn.setExamProfileJson(profiles.write(profile));

        // 投影唯一写入时机：accepted=true → slots.subjects
        ChatSlotCodec.putSubjects(turn.slots(), profile.acceptedNames());
        turn.stage(ChatStage.SUBJECT_CONFIRM);

        String joined = String.join(" / ", profile.acceptedNames());
        turn.say(turn.editing() ? StageTexts.subjectUpdated(joined) : StageTexts.examSubjectsAccepted(joined), joined);
    }

    private void editExamSubjects(Turn turn, boolean reject) {
        requireStage(turn, ChatStage.EXAM_PROFILE);
        ExamProfile profile = profiles.read(turn.examProfileJson(), ChatSlotCodec.goalType(turn.slots()));
        profiles.clearSubjects(profile);
        turn.setExamProfileJson(profiles.write(profile));
        ChatSlotCodec.clearSubjects(turn.slots());
        turn.stage(ChatStage.EXAM_PROFILE);
        turn.say(reject ? StageTexts.EXAM_SUBJECTS_REJECTED : StageTexts.EXAM_PROFILE_SUBJECTS_ASK);
    }

    private ExamTypeService.ExamTypeConfig configOf(Turn turn, ExamProfile profile) {
        String examCode = profile.getFields().get("examCode");
        if (examCode == null || examCode.isBlank()) {
            String hint = (ChatSlotCodec.goalDetail(turn.slots()) == null ? "" : ChatSlotCodec.goalDetail(turn.slots()))
                    + " " + (ChatSlotCodec.title(turn.slots()) == null ? "" : ChatSlotCodec.title(turn.slots()));
            examCode = examTypes.resolveExamCode(ChatSlotCodec.goalType(turn.slots()), hint);
        }
        return examTypes.get(examCode);
    }

    private static List<String> subjectNames(ExamProfile profile) {
        List<String> names = new ArrayList<>();
        if (profile.getSubjects() != null) {
            for (com.timeplanner.plan.chat.dto.ExamSubject subject : profile.getSubjects()) {
                if (subject != null && subject.getName() != null && !subject.getName().isBlank()) {
                    names.add(subject.getName());
                }
            }
        }
        return names;
    }

    private static void requireStage(Turn turn, ChatStage expected) {
        if (turn.stage() != expected) {
            throw new ChatApiException(400, "当前步骤不支持该操作");
        }
    }

    /* ------------------------------ 摘要回跳 ------------------------------ */

    private void gotoSlot(Turn turn, Map<String, Object> body) {
        String field = str(body, "field");
        ChatStage target = switch (field == null ? "" : field) {
            case ChatSlotCodec.GOAL_TYPE -> ChatStage.GOAL_TYPE;
            case ChatSlotCodec.TITLE, ChatSlotCodec.GOAL_DETAIL -> ChatStage.GOAL_DETAIL;
            case ChatSlotCodec.SUBJECTS -> hasProfile(turn)
                    ? ChatStage.EXAM_PROFILE : ChatStage.SUBJECT_CONFIRM;
            case ChatSlotCodec.DEADLINE -> ChatStage.DEADLINE;
            case ChatSlotCodec.WEEKLY_HOURS -> ChatStage.HABIT;
            case ChatSlotCodec.BASE_LEVEL -> ChatStage.ASSESS;
            case ChatSlotCodec.MATERIAL -> ChatStage.MATERIAL;
            default -> throw new ChatApiException(400, "不支持修改的字段：" + field);
        };

        ChatSlotCodec.setReturnSummary(turn.slots(), true);
        turn.suppressJump();
        turn.stage(target);
        String name = ChatSlotCodec.FIELD_NAMES.getOrDefault(field, field);
        turn.say(StageTexts.gotoSlot(name, hintOf(target)));
    }

    private static boolean hasProfile(Turn turn) {
        return turn.examProfileJson() != null && !turn.examProfileJson().isBlank();
    }

    private static String hintOf(ChatStage stage) {
        return switch (stage) {
            case GOAL_TYPE -> "点一个最接近的类型就行。";
            case GOAL_DETAIL -> "把新的目标详情发给我就行。";
            case EXAM_PROFILE -> "补充考试信息，或重新输入科目后再确认。";
            case SUBJECT_CONFIRM -> "在下方增删改后点「确认科目」。";
            case DEADLINE -> "给我一个新的日期，例如 2027-06-15。";
            case HABIT -> "告诉我每周大概多少小时，例如「每周 14 小时」。";
            case ASSESS -> "在下方选一档基础水平，或选择跳过。";
            case MATERIAL -> "粘贴新的目录，或点「跳过这一步」。";
            default -> "";
        };
    }

    /* ------------------------------ 工具 ------------------------------ */

    private static String str(Map<String, Object> body, String key) {
        Object v = body.get(key);
        return v == null ? null : String.valueOf(v);
    }

    private static BigDecimal decimal(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof Number n) {
            return BigDecimal.valueOf(n.doubleValue());
        }
        try {
            return new BigDecimal(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
```

### 3.8 `PlanChatGenerateService.java`：goalType 显式映射 + baseLevel 默认 + 投影拦截

**① `createPlan` 两行替换**：

```java
        plan.setGoalType(GoalType.parse(ChatSlotCodec.goalType(slots)).toPlanGoalType());
        plan.setBaseLevel(resolveBaseLevel(slots));
```

**② 新增静态方法**（package-private 供单测）：

```java
    /** overall 为 null（跳过/不确定）→ 系统默认 ZERO；不是用户自评 */
    static String resolveBaseLevel(Map<String, Object> slots) {
        String level = ChatSlotCodec.baseLevel(slots);
        return level == null || level.isBlank() ? "ZERO" : level;
    }
```

**③ `prepare()` 的必填校验替换**：

```java
            List<String> missing = ChatSlotCodec.validateRequiredSlots(slots, session.getExamProfileJson());
            if (!missing.isEmpty()) {
                if (missing.contains(ChatSlotCodec.EXAM_PROJECTION)) {
                    backToSubjects(session, slots);
                    return Outcome.reject(StageTexts.EXAM_PROJECTION_STALE);
                }
                return Outcome.reject(StageTexts.missingOnGenerate(ChatSlotCodec.missingText(missing)));
            }
```

**④ 新增回退方法**（照 `backToDeadline` 复制，改阶段与文案）：

```java
    private void backToSubjects(PlanChatSession session, Map<String, Object> slots) {
        ChatSlotCodec.setReturnSummary(slots, false);
        int rows = sessionMapper.casUpdate(
                session.getId(),
                session.getVersion(),
                ChatStage.SUBJECT_CONFIRM.name(),
                ChatSlotCodec.toJson(slots),
                session.getPlanId(),
                PlanChatSession.STATUS_OPEN,
                session.getDegraded(),
                session.getDegradeStreak(),
                session.getMsgCount());
        if (rows == 0) {
            throw new ChatApiException(409, "会话已更新，请重新提交");
        }
        PlanChatMessage agent = new PlanChatMessage();
        agent.setSessionId(session.getId());
        agent.setRole(PlanChatMessage.ROLE_AGENT);
        agent.setContent(StageTexts.EXAM_PROJECTION_STALE);
        agent.setStage(ChatStage.SUBJECT_CONFIRM.name());
        messageMapper.insert(agent);
    }
```

补 import：

```java
import com.timeplanner.plan.chat.enums.GoalType;
```

### 3.9 `ChatViews.java`：整类替换（新增 4 个 control）

```java
package com.timeplanner.plan.chat;

import com.timeplanner.plan.chat.dto.ChatOption;
import com.timeplanner.plan.chat.dto.ChatView;
import com.timeplanner.plan.chat.stage.ChatStage;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 阶段 → 结构化控件（与前端 chatText.js 的 FALLBACK_VIEW 同构）
 * control 闭集扩展：GOAL_TYPE_CHOICE / GOAL_TYPE_SUGGEST / EXAM_PROFILE_INPUT / EXAM_PROFILE_CONFIRM
 */
public final class ChatViews {

    private ChatViews() {
    }

    public static final int TEXT_MAX = 2000;

    /** 四类目标大类（用户点选即权威输入） */
    public static final List<ChatOption> GOAL_TYPE_OPTIONS = List.of(
            ChatOption.of("POSTGRAD", "考研", "目标院校 / 专业 + 初试科目"),
            ChatOption.of("CIVIL", "考公", "国考 / 省考 / 选调"),
            ChatOption.of("CERT", "资格证书", "教资 / 四六级 / 普通话 / 计算机二级 / 法考"),
            ChatOption.of("OTHER", "其他学习目标", "技能练习 / 自我提升"));

    public static final List<ChatOption> BASE_LEVEL_OPTIONS = List.of(
            ChatOption.of("ZERO", "零基础", "从未系统学过，需要从概念讲起"),
            ChatOption.of("BASIC", "入门基础", "了解大框架，题目做得不多"),
            ChatOption.of("INTERMEDIATE", "中等水平", "基础题稳定，难题不稳"),
            ChatOption.of("ADVANCED", "扎实进阶", "主要补薄弱环节与提速"),
            ChatOption.of("UNKNOWN", "不确定 / 跳过", "先不填，系统从基础内容开始安排"));

    private static final List<String> QUICK_HOURS = List.of("8", "14", "21");

    public static ChatView of(ChatStage stage) {
        return of(stage, Map.of(), null);
    }

    public static ChatView of(ChatStage stage, Map<String, Object> slots, String examProfileJson) {
        if (stage == null) {
            return ChatView.none();
        }
        return switch (stage) {
            case IDLE, GOAL_TYPE -> goalTypeView(slots);
            case GOAL_DETAIL -> withPlaceholder(ChatView.none(),
                    "例如：想考华南师范大学的学科教学（数学），希望一次上岸", TEXT_MAX);
            case SUBJECT_INFER -> ChatView.none();
            case EXAM_PROFILE -> examProfileView(slots, examProfileJson);
            case SUBJECT_CONFIRM -> withPlaceholder(ChatView.subjectEditor(),
                    "也可以直接输入要增删的科目", TEXT_MAX);
            case DEADLINE -> withPlaceholder(ChatView.datePicker(),
                    "例如：2027年12月 / 2027-12-20", TEXT_MAX);
            case HABIT -> withPlaceholder(
                    ChatView.number("小时/周", ChatSlotCodec.HOURS_MIN, ChatSlotCodec.HOURS_MAX,
                            new BigDecimal("0.5"), QUICK_HOURS),
                    "例如：每周 14 小时 / 每天 2 小时", TEXT_MAX);
            case ASSESS -> withPlaceholder(ChatView.choiceList(BASE_LEVEL_OPTIONS),
                    "也可以用自己的话描述基础情况", TEXT_MAX);
            case MATERIAL -> withPlaceholder(
                    ChatView.textarea(ChatSlotCodec.MATERIAL_MAX, true),
                    "粘贴教材目录或考纲要点（可跳过）", ChatSlotCodec.MATERIAL_MAX);
            case SUMMARY_CONFIRM -> withPlaceholder(ChatView.summary(),
                    "需要改哪一项，也可以直接说", TEXT_MAX);
            case GENERATING -> ChatView.none();
        };
    }

    /** 四卡片 / LLM 候选卡 */
    private static ChatView goalTypeView(Map<String, Object> slots) {
        List<Map<String, Object>> suggest = ChatSlotCodec.goalSuggest(slots);
        if (!suggest.isEmpty()) {
            List<ChatOption> options = new ArrayList<>();
            for (Map<String, Object> item : suggest) {
                double confidence = item.get("confidence") instanceof Number n ? n.doubleValue() : 0;
                String label = String.valueOf(item.getOrDefault("label", ""));
                options.add(ChatOption.of(String.valueOf(item.get("goalType")),
                        label + "（" + Math.round(confidence * 100) + "%）",
                        String.valueOf(item.getOrDefault("reason", ""))));
            }
            ChatView view = ChatView.chips(options);
            view.setControl("GOAL_TYPE_SUGGEST");
            return withPlaceholder(view, "也可以直接输入你的目标", TEXT_MAX);
        }
        ChatView view = ChatView.chips(GOAL_TYPE_OPTIONS);
        view.setControl("GOAL_TYPE_CHOICE");
        return withPlaceholder(view, "也可以直接输入，如「考研，华南师范大学学科教学数学」", TEXT_MAX);
    }

    /** EXAM_PROFILE：字段未齐 → 输入卡；科目未填 → 科目输入；都有 → 确认卡 */
    @SuppressWarnings("unchecked")
    private static ChatView examProfileView(Map<String, Object> slots, String examProfileJson) {
        Map<String, Object> payload = ChatSlotCodec.examView(slots);
        ChatView view = new ChatView();
        if (payload == null) {
            view.setControl("EXAM_PROFILE_INPUT");
            view.setPayload(new LinkedHashMap<>());
            return view;
        }
        Map<String, Object> copy = new LinkedHashMap<>(payload);

        List<Map<String, Object>> fields = copy.get("fields") instanceof List<?> list
                ? (List<Map<String, Object>>) list : List.of();
        boolean fieldsIncomplete = fields.stream().anyMatch(item -> {
            Object value = item.get("value");
            return value == null || String.valueOf(value).isBlank();
        });

        List<Map<String, Object>> subjects = subjectsOf(examProfileJson);
        if (fieldsIncomplete) {
            copy.put("mode", "FIELDS");
            view.setControl("EXAM_PROFILE_INPUT");
        } else if (subjects.isEmpty()) {
            copy.put("mode", "SUBJECTS");
            view.setControl("EXAM_PROFILE_INPUT");
        } else {
            copy.put("mode", "CONFIRM");
            copy.put("subjects", subjects);
            view.setControl("EXAM_PROFILE_CONFIRM");
        }
        view.setPayload(copy);
        return withPlaceholder(view, "补充考试信息，或输入科目", TEXT_MAX);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> subjectsOf(String examProfileJson) {
        if (examProfileJson == null || examProfileJson.isBlank()) {
            return List.of();
        }
        Map<String, Object> profile = ChatJson.readMap(examProfileJson);
        if (profile == null || !(profile.get("subjects") instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> one = new LinkedHashMap<>();
                one.put("name", map.get("name"));
                one.put("accepted", map.get("accepted"));
                one.put("sourceStatus", map.get("sourceStatus"));
                out.add(one);
            }
        }
        return out;
    }

    private static ChatView withPlaceholder(ChatView view, String placeholder, int maxLength) {
        view.setPlaceholder(placeholder);
        view.setMaxLength(maxLength);
        return view;
    }
}
```

### 3.10 `StageTexts.java`：新增文案

```java
    /* ------------------------------ R1：目标大类 / 考试信息 ------------------------------ */

    public static final String GOAL_TYPE_SUGGEST_HINT =
            "我不太确定该归到哪一类，下面给几个候选，选一个最接近的即可。";

    public static String goalTypeRecognized(String label) {
        return "我识别为「" + label + "」。确认后继续填目标详情；不对的话可以改选其他分类。";
    }

    public static String examProfileAskInitial(String label) {
        return "目标类型记为「" + label + "」。先补充这项考试的关键信息，资料仅作整理，请以官方公告为准。";
    }

    public static String examProfileAsk(List<String> missing) {
        String joined = missing == null ? "" : missing.stream()
                .map(com.timeplanner.plan.chat.service.ExamTypeService::fieldLabel)
                .reduce((a, b) -> a + "、" + b)
                .orElse("");
        return "还差：" + joined + "。请在下方补全后保存。";
    }

    public static final String EXAM_PROFILE_SUBJECTS_ASK =
            "关键信息齐了。请按「政治｜英语一｜数学一｜专业课」的格式输入科目，可写多行。\n"
            + "以下为常见科目提示，仅供参考，请以官方公告/招生目录为准。";

    public static String examProfileConfirm(String joined) {
        return "待确认科目：" + joined + "\n"
                + "以上科目未经官方核验，仅供确认参考，请以官方公告/招生目录为准。";
    }

    public static String examSubjectsAccepted(String joined) {
        return "科目已确认：" + joined + "。\n接下来确认考试日期。";
    }

    public static final String EXAM_SUBJECTS_REJECTED = "已取消本次科目，请重新输入。";

    public static final String EXAM_PROFILE_UNSUPPORTED =
            "这类考试的配置还没准备好，请先换一个目标类型，或改用手动补充。";

    public static final String EXAM_PROJECTION_STALE =
            "科目资料已变更，请重新确认科目后再生成。";
```

`ASSESS` 区新增：

```java
    public static final String ASSESS_SKIPPED =
            "这次先不填基础水平，系统会从基础内容开始安排（这不代表你零基础）。\n"
            + "有教材目录或考纲要点吗？可以粘贴，也可以跳过。";
```

### 3.11 `ChatLlmService.java`：暴露模板调用 + V2 抽取

**① 常量**：

```java
    public static final String CODE_GOAL_TYPE_SUGGEST = "CHAT_GOAL_TYPE_SUGGEST";
    public static final String CODE_GOAL_DETAIL_V2 = "CHAT_GOAL_DETAIL_V2";
```

**② 新增方法**：

```java
    /** 给 GoalTypeSuggestService 用的通用模板调用；失败返回 null（降级不抛异常） */
    public JsonNode callTemplate(String code, String scene, Long userId, Map<String, String> vars) {
        return call(code, scene, userId, vars);
    }

    /** 目标详情抽取 V2：只抽详情 + 标题，不推断科目 */
    public GoalDetailExtraction extractGoalDetailV2(Long userId, String goalType, String text) {
        JsonNode node = call(CODE_GOAL_DETAIL_V2, SCENE_EXTRACT, userId, Map.of(
                "goalType", nvl(goalType),
                "userText", nvl(text)));
        if (node == null) {
            return null;
        }
        return new GoalDetailExtraction(
                node.path("goalDetail").asText(""),
                node.path("titleSuggestion").asText(""),
                node.path("needClarify").asBoolean(false),
                node.path("clarification").asText(""));
    }
```

### 3.12 配套三处小改（不改会漏提示/编译不过）

**(1) `MaterialHandler`**：把 `ChatSlotCodec.validateRequiredSlots(slots)` 改为：

```java
        List<String> missing = ChatSlotCodec.validateRequiredSlots(turn.slots(), turn.examProfileJson());
```

若 `summaryText(Map<String, Object> slots)` 是静态方法，加一个重载并让原方法委托：

```java
    public static String summaryText(Map<String, Object> slots) {
        return summaryText(slots, null);
    }

    public static String summaryText(Map<String, Object> slots, String examProfileJson) {
        return StageTexts.summaryPrompt(ChatSlotCodec.missingText(
                ChatSlotCodec.validateRequiredSlots(slots, examProfileJson)));
    }
```

**(2) `SummaryHandler`**：同样把校验改成带 `turn.examProfileJson()` 的重载。

**(3) `PlanChatService`**：`ChatConfirmOps` 改为 Bean 后，构造器与调用点同步：

```java
    private final ChatConfirmOps confirmOps;

    public PlanChatService(/* 现有参数 */, ChatConfirmOps confirmOps) {
        /* 现有赋值 */
        this.confirmOps = confirmOps;
    }
```

```java
        // 原：ChatConfirmOps.apply(turn, opKind, payload);
        confirmOps.apply(turn, opKind, payload);
```

---

## 4. C4 · 前端（4 个新 Vue + 2 个改动；`planChat.js` / `chatSessionCore.js` 不动）

> 校正：所有操作都走 `POST /confirm`，前端不需要新增 API；`chatSessionCore.js` 的"整体替换"语义也不需要改。

### 4.1 `time-planner-web/src/views/plan/chat/GoalTypeChoiceCard.vue`（新增）

```vue
<template>
  <div class="goal-cards">
    <button
      v-for="opt in options"
      :key="opt.value"
      type="button"
      class="goal-card"
      :disabled="busy"
      @click="pick(opt)"
    >
      <b>{{ opt.label }}</b>
      <small>{{ opt.hint }}</small>
    </button>
  </div>
</template>

<script setup>
const props = defineProps({
  options: { type: Array, default: () => [] },
  busy: { type: Boolean, default: false }
})
const emit = defineEmits(['confirm'])

const pick = opt => {
  if (props.busy) return
  emit('confirm', {
    opKind: 'SET_GOAL_TYPE',
    payload: { goalType: opt.value, goalTypeLabel: opt.label }
  })
}
</script>

<style scoped>
.goal-cards { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; padding: 0 18px 12px; }
.goal-card {
  text-align: left; border: 1px solid #e2e8f0; background: #fff; border-radius: 10px;
  padding: 13px 14px; cursor: pointer; font-family: inherit;
  display: flex; flex-direction: column; gap: 5px; transition: border-color .15s, background .15s;
}
.goal-card:hover:not(:disabled) { border-color: #a9c9ea; background: #f8fbff; }
.goal-card b { color: #263445; font-size: 14px; }
.goal-card small { color: #8a96a6; font-size: 12px; line-height: 1.5; }
.goal-card:disabled { opacity: .55; cursor: not-allowed; }
@media (max-width: 640px) { .goal-cards { grid-template-columns: 1fr; } }
</style>
```

### 4.2 `time-planner-web/src/views/plan/chat/GoalTypeSuggestCard.vue`（新增）

```vue
<template>
  <div class="suggest">
    <button
      v-for="opt in options"
      :key="opt.value"
      type="button"
      class="suggest-item"
      :disabled="busy"
      @click="pick(opt)"
    >
      <b>{{ opt.label }}</b>
      <small v-if="opt.hint">{{ opt.hint }}</small>
    </button>
  </div>
</template>

<script setup>
const props = defineProps({
  options: { type: Array, default: () => [] },
  busy: { type: Boolean, default: false }
})
const emit = defineEmits(['confirm'])

const pick = opt => {
  if (props.busy) return
  emit('confirm', {
    opKind: 'SET_GOAL_TYPE',
    payload: { goalType: opt.value, goalTypeLabel: String(opt.label).replace(/（.*?）$/, '') }
  })
}
</script>

<style scoped>
.suggest { display: flex; flex-direction: column; gap: 8px; padding: 0 18px 12px; }
.suggest-item {
  text-align: left; border: 1px solid #e5eaf0; background: #fff; border-radius: 9px;
  padding: 10px 13px; cursor: pointer; font-family: inherit;
  display: flex; flex-direction: column; gap: 3px;
}
.suggest-item:hover:not(:disabled) { border-color: #a9c9ea; }
.suggest-item b { font-size: 13px; color: #33465c; }
.suggest-item small { color: #98a2af; font-size: 12px; }
.suggest-item:disabled { opacity: .55; cursor: not-allowed; }
</style>
```

### 4.3 `time-planner-web/src/views/plan/chat/ExamProfileInputCard.vue`（新增）

```vue
<template>
  <div class="exam-input">
    <div class="notice">{{ payload.notice || '资料未经官方核验，仅供参考，请以官方公告为准' }}</div>

    <!-- 字段模式 -->
    <template v-if="mode === 'FIELDS'">
      <div v-for="field in fields" :key="field.key" class="field-row">
        <label>{{ field.label }}</label>
        <el-input v-model="draft[field.key]" size="small" maxlength="128" :placeholder="`请填写${field.label}`" />
      </div>
      <div class="actions">
        <el-button size="small" type="primary" :loading="busy" :disabled="!hasAny" @click="saveFields">
          保存并继续
        </el-button>
      </div>
    </template>

    <!-- 科目模式 -->
    <template v-else>
      <div class="subject-tip">请按「政治｜英语一｜数学一｜专业课」格式输入，可写多行。</div>
      <div v-if="suggestions.length" class="chips">
        <button v-for="s in suggestions" :key="s" type="button" class="chip" :disabled="busy" @click="toggle(s)">
          {{ s }}
        </button>
      </div>
      <el-input
        v-model="subjectText"
        type="textarea"
        :rows="4"
        resize="none"
        maxlength="500"
        placeholder="政治｜英语一｜数学一｜专业课"
      />
      <div class="actions">
        <el-button size="small" type="primary" :loading="busy" :disabled="!subjectText.trim()" @click="submitSubjects">
          保存科目并核对
        </el-button>
      </div>
    </template>
  </div>
</template>

<script setup>
import { computed, reactive, ref, watch } from 'vue'

const props = defineProps({
  payload: { type: Object, default: () => ({}) },
  busy: { type: Boolean, default: false }
})
const emit = defineEmits(['confirm', 'send'])

const mode = computed(() => props.payload.mode || 'FIELDS')
const fields = computed(() => props.payload.fields || [])
const suggestions = computed(() => props.payload.subjectSuggestion || [])
const draft = reactive({})
const subjectText = ref('')

watch(
  () => props.payload,
  value => {
    Object.keys(draft).forEach(key => delete draft[key])
    ;(value.fields || []).forEach(field => {
      draft[field.key] = field.value || ''
    })
    subjectText.value = ''
  },
  { immediate: true, deep: true }
)

const hasAny = computed(() => Object.values(draft).some(v => String(v || '').trim()))

const saveFields = () => {
  const values = {}
  Object.entries(draft).forEach(([key, value]) => {
    if (String(value || '').trim()) values[key] = String(value).trim()
  })
  if (!Object.keys(values).length) return
  emit('confirm', { opKind: 'SET_EXAM_FIELDS', payload: { fields: values } })
}

const toggle = name => {
  const parts = subjectText.value.split(/[｜|、,，;；\n]+/).map(s => s.trim()).filter(Boolean)
  const next = parts.includes(name) ? parts.filter(s => s !== name) : [...parts, name]
  subjectText.value = next.join('｜')
}

const submitSubjects = () => {
  const text = subjectText.value.trim()
  if (!text) return
  // 走文本通道：服务端 EXAM_PROFILE handler 负责解析为科目数组
  emit('send', text)
}
</script>

<style scoped>
.exam-input { padding: 0 18px 12px; display: flex; flex-direction: column; gap: 10px; }
.notice {
  background: #fdf8ee; border: 1px solid #f3e3c8; color: #96702c;
  border-radius: 8px; padding: 8px 10px; font-size: 12px;
}
.field-row { display: grid; grid-template-columns: 92px 1fr; align-items: center; gap: 10px; }
.field-row label { font-size: 12px; color: #788699; }
.subject-tip { font-size: 12px; color: #8a96a6; }
.chips { display: flex; flex-wrap: wrap; gap: 8px; }
.chip {
  border: 1px solid #dce4ed; background: #fff; border-radius: 8px;
  padding: 6px 10px; color: #405269; font-size: 12px; cursor: pointer; font-family: inherit;
}
.chip:hover:not(:disabled) { border-color: #a9c9ea; color: #2878c6; }
.actions { display: flex; justify-content: flex-end; }
</style>
```

### 4.4 `time-planner-web/src/views/plan/chat/ExamProfileConfirmCard.vue`（新增）

```vue
<template>
  <div class="exam-confirm">
    <div class="notice">以上科目未经官方核验，仅供确认参考，请以官方公告/招生目录为准。</div>
    <ul class="subjects">
      <li v-for="(item, index) in subjects" :key="index">
        <span>{{ item.name }}</span>
        <small>{{ item.sourceStatus === 'UNVERIFIED' ? '手动输入 · 未核验' : item.sourceStatus }}</small>
      </li>
    </ul>
    <div class="actions">
      <el-button size="small" :disabled="busy" @click="reject">取消</el-button>
      <el-button size="small" :disabled="busy" @click="edit">修改</el-button>
      <el-button size="small" type="primary" :loading="busy" :disabled="!subjects.length" @click="accept">
        确认科目并继续
      </el-button>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  payload: { type: Object, default: () => ({}) },
  busy: { type: Boolean, default: false }
})
const emit = defineEmits(['confirm'])

const subjects = computed(() => props.payload.subjects || [])

const accept = () => emit('confirm', { opKind: 'ACCEPT_EXAM_SUBJECTS', payload: {} })
const edit = () => emit('confirm', { opKind: 'EDIT_EXAM_SUBJECTS', payload: {} })
const reject = () => emit('confirm', { opKind: 'REJECT_EXAM_SUBJECTS', payload: {} })
</script>

<style scoped>
.exam-confirm { padding: 0 18px 12px; display: flex; flex-direction: column; gap: 10px; }
.notice {
  background: #fdf8ee; border: 1px solid #f3e3c8; color: #96702c;
  border-radius: 8px; padding: 8px 10px; font-size: 12px;
}
.subjects { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 6px; }
.subjects li {
  display: flex; align-items: center; justify-content: space-between;
  border: 1px solid #eef1f4; border-radius: 8px; padding: 8px 10px; font-size: 13px; color: #33465c;
}
.subjects small { color: #98a2af; font-size: 11px; }
.actions { display: flex; justify-content: flex-end; gap: 8px; }
</style>
```

### 4.5 `StageControl.vue`：加 4 个分支 + 跳过分支

**模板**：在 `<!-- 摘要核对 -->` 之前插入：

```vue
    <!-- 目标大类：四卡片 -->
    <GoalTypeChoiceCard
      v-else-if="v.control === 'GOAL_TYPE_CHOICE'"
      :options="options"
      :busy="busy"
      @confirm="$emit('confirm', $event)"
    />

    <!-- 自由文本候选 / 关键词识别确认 -->
    <GoalTypeSuggestCard
      v-else-if="v.control === 'GOAL_TYPE_SUGGEST'"
      :options="options"
      :busy="busy"
      @confirm="$emit('confirm', $event)"
    />

    <!-- 考试信息：字段 / 科目输入 -->
    <ExamProfileInputCard
      v-else-if="v.control === 'EXAM_PROFILE_INPUT'"
      :payload="v.payload || {}"
      :busy="busy"
      @confirm="$emit('confirm', $event)"
      @send="$emit('send', $event)"
    />

    <!-- 考试信息：科目确认 -->
    <ExamProfileConfirmCard
      v-else-if="v.control === 'EXAM_PROFILE_CONFIRM'"
      :payload="v.payload || {}"
      :busy="busy"
      @confirm="$emit('confirm', $event)"
    />
```

**脚本**：补 import：

```js
import GoalTypeChoiceCard from './GoalTypeChoiceCard.vue'
import GoalTypeSuggestCard from './GoalTypeSuggestCard.vue'
import ExamProfileInputCard from './ExamProfileInputCard.vue'
import ExamProfileConfirmCard from './ExamProfileConfirmCard.vue'
```

**`pickChoice` 的 ASSESS 分支**替换为（支持"不确定/跳过"）：

```js
  if (props.stage === 'ASSESS') {
    if (opt.value === 'UNKNOWN') {
      emit('confirm', { opKind: 'SKIP_BASE_LEVEL', payload: {} })
      return
    }
    emit('confirm', { opKind: 'SET_BASE_LEVEL', payload: { baseLevel: opt.value } })
    return
  }
```

### 4.6 `chatText.js`：控件兜底、四类选项、步骤映射

**① `GOAL_TYPE_OPTIONS`** 整体替换：

```js
export const GOAL_TYPE_OPTIONS = [
  { label: '考研', value: 'POSTGRAD', goalType: 'POSTGRAD', hint: '目标院校 / 专业 + 初试科目' },
  { label: '考公', value: 'CIVIL', goalType: 'CIVIL', hint: '国考 / 省考 / 选调' },
  { label: '资格证书', value: 'CERT', goalType: 'CERT', hint: '教资 / 四六级 / 普通话 / 计算机二级 / 法考' },
  { label: '其他学习目标', value: 'OTHER', goalType: 'OTHER', hint: '技能练习 / 自我提升' }
]
```

**② `STAGE_TO_STEP`** 增加一行：

```js
  EXAM_PROFILE: 3,
```

**③ `FALLBACK_VIEW`**：

```js
  IDLE: { control: 'GOAL_TYPE_CHOICE', options: GOAL_TYPE_OPTIONS },
  GOAL_TYPE: { control: 'GOAL_TYPE_CHOICE', options: GOAL_TYPE_OPTIONS },
  EXAM_PROFILE: { control: 'EXAM_PROFILE_INPUT', payload: {} },
```

**④ `CONTROL_SET`**：

```js
const CONTROL_SET = [
  'CHIPS', 'CHOICE_LIST', 'SUBJECT_EDITOR', 'DATE_PICKER', 'NUMBER', 'TEXTAREA', 'SUMMARY', 'NONE',
  'GOAL_TYPE_CHOICE', 'GOAL_TYPE_SUGGEST', 'EXAM_PROFILE_INPUT', 'EXAM_PROFILE_CONFIRM'
]
```

**⑤ `ASSESS` 兜底选项**追加一项：

```js
      { value: 'UNKNOWN', label: '不确定 / 跳过', hint: '先不填，系统从基础内容开始安排' }
```

**⑥ `resolveGoalType`** 替换为：

```js
export function resolveGoalType(option = {}) {
  const value = option.goalType || option.value
  if (['POSTGRAD', 'CIVIL', 'CERT', 'OTHER', 'EXAM', 'SKILL'].includes(value)) return value
  const label = String(option.label || '')
  return /升学|考研|考公|考编|高考|专升本|保研|四六级|雅思|托福|语言考试/.test(label) ? 'EXAM' : 'OTHER'
}
```

**⑦ `slotRows` 的目标类型与基础水平展示**（`GOAL_TYPE_TEXT` 放在模块级、`slotRows` 之前）：

```js
  const GOAL_TYPE_TEXT = {
    POSTGRAD: '考研', CIVIL: '考公', CERT: '资格证书', OTHER: '其他学习目标',
    EXAM: '升学考试', SKILL: '技能学习'
  }
```

```js
    {
      key: 'goalType',
      label: '目标类型',
      value: s.goalTypeLabel || GOAL_TYPE_TEXT[s.goalType] || '',
      empty: '待选择'
    },
```

```js
    {
      key: 'baseLevel',
      label: '基础水平',
      value: s.baseLevel
        ? (BASE_LEVEL_TEXT[s.baseLevel] || '')
        : (s.baseLevelSkipped ? '未提供（系统默认基础起步）' : ''),
      empty: '待填写'
    }
```

> `chatSessionCore.js` 与 `planChat.js` **不需要改**：新 view 由 `normalizeView` 的 `CONTROL_SET` 放行，新操作都走既有 confirm 端点。

---

## 5. C5 · 测试（8 个文件，覆盖 R1 清单 7 类 + ASSESS 跳过）

### 5.1 `GoalTypeHandlerTest.java`

```java
package com.timeplanner.plan.chat;

import com.timeplanner.plan.chat.entity.PlanChatSession;
import com.timeplanner.plan.chat.llm.ChatLlmService;
import com.timeplanner.plan.chat.service.GoalTypeSuggestService;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.Turn;
import com.timeplanner.plan.chat.stage.handler.GoalTypeHandler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class GoalTypeHandlerTest {

    private static Turn turn(String text) {
        PlanChatSession session = new PlanChatSession();
        session.setStage(ChatStage.GOAL_TYPE.name());
        session.setUserId(1L);
        return new Turn(session, ChatSlotCodec.empty(), text, true, LocalDate.of(2026, 11, 13));
    }

    private static GoalTypeHandler handler(List<GoalTypeSuggestService.Candidate> candidates) {
        GoalTypeSuggestService stub = new GoalTypeSuggestService(mock(ChatLlmService.class)) {
            @Override
            public SuggestResult suggest(Long userId, String userText) {
                return new SuggestResult(candidates, true);
            }
        };
        return new GoalTypeHandler(stub);
    }

    @Test
    @DisplayName("纯肯定命中：只给识别确认卡，不落库")
    void pureHit() {
        Turn turn = turn("我想考研");
        handler(List.of()).handle(turn);

        assertNull(ChatSlotCodec.goalType(turn.slots()));
        assertEquals(ChatStage.GOAL_TYPE, turn.stage());
        assertEquals(1, ChatSlotCodec.goalSuggest(turn.slots()).size());
        assertEquals("POSTGRAD", ChatSlotCodec.goalSuggest(turn.slots()).get(0).get("goalType"));
    }

    @Test
    @DisplayName("否定句：规则不可信，升级 LLM 候选")
    void negationEscalates() {
        Turn turn = turn("我不考研，想学吉他");
        handler(List.of(new GoalTypeSuggestService.Candidate("OTHER", "其他学习目标", 0.8, "想学吉他")))
                .handle(turn);

        assertNull(ChatSlotCodec.goalType(turn.slots()));
        List<Map<String, Object>> suggest = ChatSlotCodec.goalSuggest(turn.slots());
        assertEquals(1, suggest.size());
        assertEquals("OTHER", suggest.get(0).get("goalType"));
    }

    @Test
    @DisplayName("并列句：命中两类也升级 LLM 候选")
    void parallelEscalates() {
        Turn turn = turn("考研和吉他都想学");
        handler(List.of(new GoalTypeSuggestService.Candidate("POSTGRAD", "考研", 0.55, "并列目标")))
                .handle(turn);

        assertEquals("POSTGRAD", ChatSlotCodec.goalSuggest(turn.slots()).get(0).get("goalType"));
        assertNull(ChatSlotCodec.goalType(turn.slots()));
    }

    @Test
    @DisplayName("未命中且无候选：留在 GOAL_TYPE 重问，四卡片兜底")
    void noHitFallback() {
        Turn turn = turn("你好");
        handler(List.of()).handle(turn);

        assertTrue(ChatSlotCodec.goalSuggest(turn.slots()).isEmpty());
        assertEquals(ChatStage.GOAL_TYPE, turn.stage());
    }
}
```

### 5.2 `GoalTypeSuggestServiceTest.java`

```java
package com.timeplanner.plan.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.timeplanner.plan.chat.llm.ChatLlmService;
import com.timeplanner.plan.chat.service.GoalTypeSuggestService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GoalTypeSuggestServiceTest {

    private static ChatLlmService llm(boolean enabled, String json) throws Exception {
        ChatLlmService llm = mock(ChatLlmService.class);
        when(llm.enabled()).thenReturn(enabled);
        when(llm.callTemplate(anyString(), anyString(), anyLong(), any()))
                .thenReturn(json == null ? null : new ObjectMapper().readTree(json));
        return llm;
    }

    @Test
    @DisplayName("候选解析：非法枚举丢弃，最多 3 个")
    void parseCandidates() throws Exception {
        GoalTypeSuggestService service = new GoalTypeSuggestService(llm(true,
                "{\"candidates\":["
                + "{\"goalType\":\"POSTGRAD\",\"confidence\":0.9,\"reason\":\"考研\"},"
                + "{\"goalType\":\"BAD\",\"confidence\":0.9,\"reason\":\"非法\"},"
                + "{\"goalType\":\"OTHER\",\"confidence\":0.4,\"reason\":\"技能\"}]}"));

        var result = service.suggest(1L, "想提升自己");

        assertEquals(2, result.candidates().size());
        assertTrue(result.attempted());
        assertEquals("POSTGRAD", result.candidates().get(0).goalType());
        assertEquals(0.4, result.candidates().get(1).confidence(), 0.0001);
    }

    @Test
    @DisplayName("低置信度仍返回候选，但由前端强制二次确认")
    void lowConfidenceKept() throws Exception {
        GoalTypeSuggestService service = new GoalTypeSuggestService(llm(true,
                "{\"candidates\":[{\"goalType\":\"CIVIL\",\"confidence\":0.3,\"reason\":\"提到编制\"}]}"));

        var result = service.suggest(1L, "想考个编制");

        assertEquals(1, result.candidates().size());
        assertTrue(result.candidates().get(0).confidence() < 0.6);
    }

    @Test
    @DisplayName("LLM 关闭：不尝试、不参与降级 streak")
    void disabled() {
        var result = new GoalTypeSuggestService(llm(false, null)).suggest(1L, "考研");

        assertFalse(result.attempted());
        assertTrue(result.candidates().isEmpty());
    }
}
```

### 5.3 `GoalTypeMappingTest.java`

```java
package com.timeplanner.plan.chat;

import com.timeplanner.plan.chat.enums.GoalType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GoalTypeMappingTest {

    @Test
    @DisplayName("四类新值 → EXAM/SKILL")
    void newValues() {
        assertEquals("EXAM", GoalType.POSTGRAD.toPlanGoalType());
        assertEquals("EXAM", GoalType.CIVIL.toPlanGoalType());
        assertEquals("EXAM", GoalType.CERT.toPlanGoalType());
        assertEquals("SKILL", GoalType.OTHER.toPlanGoalType());
    }

    @Test
    @DisplayName("旧值兜底直通，旧会话行为不变")
    void legacyValues() {
        assertEquals("EXAM", GoalType.EXAM.toPlanGoalType());
        assertEquals("SKILL", GoalType.SKILL.toPlanGoalType());
    }

    @Test
    @DisplayName("未知/空值拒绝生成（400）")
    void unknownRejected() {
        ChatApiException e = assertThrows(ChatApiException.class, () -> GoalType.parse("UNKNOWN"));
        assertEquals(400, e.getStatus());
        assertThrows(ChatApiException.class, () -> GoalType.parse(null));
    }
}
```

### 5.4 `ExamProfileServiceTest.java`

```java
package com.timeplanner.plan.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.timeplanner.plan.chat.dto.ExamProfile;
import com.timeplanner.plan.chat.service.ExamProfileService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExamProfileServiceTest {

    private final ExamProfileService service = new ExamProfileService(new ObjectMapper());

    @Test
    @DisplayName("写入/读取：字段与科目往返不丢")
    void writeAndRead() {
        ExamProfile profile = ExamProfile.empty("POSTGRAD");
        profile.getFields().put("school", "深圳大学");
        service.withSubjects(profile, List.of("思想政治理论", "英语一"));

        ExamProfile read = service.read(service.write(profile), "POSTGRAD");

        assertEquals("深圳大学", read.getFields().get("school"));
        assertEquals(2, read.getSubjects().size());
        assertTrue(read.acceptedNames().isEmpty(), "未确认前 accepted 全为 false");
    }

    @Test
    @DisplayName("确认后 acceptedNames 有值，清空后回到空")
    void acceptAndClear() {
        ExamProfile profile = service.withSubjects(ExamProfile.empty("POSTGRAD"), List.of("英语一", "数学一"));
        service.acceptAll(profile);
        assertEquals(List.of("英语一", "数学一"), profile.acceptedNames());

        service.clearSubjects(profile);
        assertTrue(profile.acceptedNames().isEmpty());
    }

    @Test
    @DisplayName("坏 JSON 不阻断会话：按空档案处理")
    void brokenJson() {
        ExamProfile read = service.read("{bad json", "CIVIL");
        assertEquals("CIVIL", read.getGoalType());
        assertTrue(read.getFields().isEmpty());
    }
}
```

### 5.5 `ExamProfileHandlerTest.java`

```java
package com.timeplanner.plan.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.timeplanner.plan.chat.entity.PlanChatSession;
import com.timeplanner.plan.chat.mapper.ExamTypeConfigMapper;
import com.timeplanner.plan.chat.service.ExamProfileService;
import com.timeplanner.plan.chat.service.ExamTypeService;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.Turn;
import com.timeplanner.plan.chat.stage.handler.ExamProfileHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ExamProfileHandlerTest {

    private ExamTypeConfigMapper mapper;
    private ExamTypeService examTypes;
    private ExamProfileService profiles;
    private ExamProfileHandler handler;
    private ChatConfirmOps ops;

    @BeforeEach
    void setUp() {
        mapper = mock(ExamTypeConfigMapper.class);
        Map<String, Object> row = new HashMap<>();
        row.put("target_type", "POSTGRAD");
        row.put("exam_code", "POSTGRAD_DEFAULT");
        row.put("display_name", "考研");
        row.put("required_fields", "[\"school\",\"college\",\"major\",\"enrollYear\"]");
        row.put("optional_fields", "[]");
        row.put("subject_suggestion", null);
        row.put("prompt_template_code", null);
        when(mapper.selectActive()).thenReturn(List.of(row));

        examTypes = new ExamTypeService(mapper, new ObjectMapper());
        profiles = new ExamProfileService(new ObjectMapper());
        handler = new ExamProfileHandler(examTypes, profiles);
        ops = new ChatConfirmOps(examTypes, profiles);
    }

    private static Turn turn(Map<String, Object> slots, String text) {
        PlanChatSession session = new PlanChatSession();
        session.setStage(ChatStage.EXAM_PROFILE.name());
        session.setUserId(1L);
        return new Turn(session, slots, text, false, LocalDate.of(2026, 11, 13));
    }

    private static Map<String, Object> slots() {
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putGoalType(slots, "POSTGRAD", "考研");
        return slots;
    }

    @Test
    @DisplayName("字段不齐：留在 EXAM_PROFILE 追问")
    void askFields() {
        Turn turn = turn(slots(), "");
        handler.handle(turn);

        assertEquals(ChatStage.EXAM_PROFILE, turn.stage());
        assertTrue(turn.examProfileJson().contains("examCode"));
    }

    @Test
    @DisplayName("字段齐 + 手动输入科目 → 待确认（accepted=false）")
    void manualSubjects() {
        Turn turn = turn(slots(), "");
        ops.apply(turn, "SET_EXAM_FIELDS", Map.of("fields", Map.of(
                "school", "深圳大学", "college", "计算机学院", "major", "软件工程", "enrollYear", "2027")));

        Turn subjectTurn = turn(turn.slots(), "政治｜英语一｜数学一");
        subjectTurn.setExamProfileJson(turn.examProfileJson());
        handler.handle(subjectTurn);

        assertEquals(ChatStage.EXAM_PROFILE, subjectTurn.stage());
        var profile = profiles.read(subjectTurn.examProfileJson(), "POSTGRAD");
        assertEquals(3, profile.getSubjects().size());
        assertTrue(profile.acceptedNames().isEmpty());
    }

    @Test
    @DisplayName("ACCEPT → 投影到 slots.subjects 并进 SUBJECT_CONFIRM")
    void acceptProjects() {
        Turn turn = turn(slots(), "");
        ops.apply(turn, "SET_EXAM_FIELDS", Map.of("fields", Map.of(
                "school", "深圳大学", "college", "计算机学院", "major", "软件工程", "enrollYear", "2027")));

        Turn subjectTurn = turn(turn.slots(), "政治｜英语一");
        subjectTurn.setExamProfileJson(turn.examProfileJson());
        handler.handle(subjectTurn);

        Turn acceptTurn = turn(subjectTurn.slots(), null);
        acceptTurn.setExamProfileJson(subjectTurn.examProfileJson());
        ops.apply(acceptTurn, "ACCEPT_EXAM_SUBJECTS", Map.of());

        assertEquals(ChatStage.SUBJECT_CONFIRM, acceptTurn.stage());
        assertEquals(List.of("政治", "英语一"), ChatSlotCodec.subjects(acceptTurn.slots()));
    }
}
```

> `Turn` 现有构造器接受 `String text`，`hasText()` 已处理 `null`，测试可直接传 `null`。

### 5.6 `SlotProjectionConsistencyTest.java`

```java
package com.timeplanner.plan.chat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlotProjectionConsistencyTest {

    private static Map<String, Object> fullSlots(List<String> subjects) {
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putGoalType(slots, "POSTGRAD", "考研");
        ChatSlotCodec.putTitle(slots, "考研 · 软件工程");
        ChatSlotCodec.putSubjects(slots, subjects);
        ChatSlotCodec.putDeadline(slots, LocalDate.of(2027, 12, 20));
        ChatSlotCodec.putWeeklyHours(slots, new BigDecimal("14"));
        ChatSlotCodec.putBaseLevel(slots, "BASIC");
        return slots;
    }

    private static String profileJson(String... acceptedNames) {
        StringBuilder subjects = new StringBuilder();
        for (String name : acceptedNames) {
            if (subjects.length() > 0) subjects.append(",");
            subjects.append("{\"name\":\"").append(name).append("\",\"accepted\":true,\"sourceStatus\":\"UNVERIFIED\"}");
        }
        return "{\"schema\":1,\"goalType\":\"POSTGRAD\",\"fields\":{},\"subjects\":[" + subjects + "]}";
    }

    @Test
    @DisplayName("投影一致：允许生成")
    void consistent() {
        Map<String, Object> slots = fullSlots(List.of("政治", "英语一"));
        assertFalse(ChatSlotCodec.validateRequiredSlots(slots, profileJson("政治", "英语一"))
                .contains(ChatSlotCodec.EXAM_PROJECTION));
    }

    @Test
    @DisplayName("投影不一致：拦截并提示重新确认科目")
    void mismatch() {
        Map<String, Object> slots = fullSlots(List.of("政治"));
        assertTrue(ChatSlotCodec.validateRequiredSlots(slots, profileJson("政治", "英语一"))
                .contains(ChatSlotCodec.EXAM_PROJECTION));
    }

    @Test
    @DisplayName("无 exam_profile_json 的旧会话：不受影响")
    void legacyUnaffected() {
        Map<String, Object> slots = fullSlots(List.of("政治"));
        assertTrue(ChatSlotCodec.validateRequiredSlots(slots, null).isEmpty());
    }
}
```

### 5.7 `BaseLevelProjectionTest.java`

```java
package com.timeplanner.plan.chat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BaseLevelProjectionTest {

    @Test
    @DisplayName("明确 overall → 同值落库")
    void explicitLevel() {
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putBaseLevel(slots, "INTERMEDIATE");
        assertEquals("INTERMEDIATE", PlanChatGenerateService.resolveBaseLevel(slots));
    }

    @Test
    @DisplayName("跳过 → 槽位仍为空，生成时显式写 ZERO")
    void skippedToZero() {
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putBaseLevelSkipped(slots, true);
        assertEquals("ZERO", PlanChatGenerateService.resolveBaseLevel(slots));

        Map<String, Object> full = ChatSlotCodec.empty();
        ChatSlotCodec.putGoalType(full, "OTHER", "其他学习目标");
        ChatSlotCodec.putTitle(full, "吉他入门");
        ChatSlotCodec.putSubjects(full, List.of("基础训练"));
        ChatSlotCodec.putDeadline(full, LocalDate.of(2027, 1, 1));
        ChatSlotCodec.putWeeklyHours(full, new BigDecimal("7"));
        ChatSlotCodec.putBaseLevelSkipped(full, true);

        assertFalse(ChatSlotCodec.validateRequiredSlots(full).contains(ChatSlotCodec.BASE_LEVEL));
    }

    @Test
    @DisplayName("再选真实档位：清掉跳过标记")
    void realLevelClearsSkip() {
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putBaseLevelSkipped(slots, true);
        ChatSlotCodec.putBaseLevel(slots, "BASIC");

        assertFalse(Boolean.TRUE.equals(slots.get(ChatSlotCodec.BASE_LEVEL_SKIPPED)));
        assertEquals("BASIC", ChatSlotCodec.baseLevel(slots));
    }
}
```

### 5.8 `AssessHandlerSkipTest.java`

```java
package com.timeplanner.plan.chat;

import com.timeplanner.plan.chat.entity.PlanChatSession;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.Turn;
import com.timeplanner.plan.chat.stage.handler.AssessHandler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AssessHandlerSkipTest {

    @Test
    @DisplayName("跳过：baseLevel 保持 null，标记 skipped，进 MATERIAL")
    void skip() {
        PlanChatSession session = new PlanChatSession();
        session.setStage(ChatStage.ASSESS.name());
        session.setUserId(1L);
        Map<String, Object> slots = ChatSlotCodec.empty();
        Turn turn = new Turn(session, slots, "不确定，先跳过", false, LocalDate.of(2026, 11, 13));

        new AssessHandler().handle(turn);

        assertEquals(ChatStage.MATERIAL, turn.stage());
        assertNull(ChatSlotCodec.baseLevel(slots));
        assertTrue(Boolean.TRUE.equals(slots.get(ChatSlotCodec.BASE_LEVEL_SKIPPED)));
    }
}
```

> `AssessHandler` 新增了 `isSkip`，原有四档关键词映射不变，旧测试继续通过。

---

## 6. 落地顺序与验证

| 批次 | 动作 | 验证 |
|------|------|------|
| C1 | 依次执行 4 个 SQL | `SELECT * FROM exam_type_config;` 11 行；`SHOW COLUMNS FROM plan_chat_session LIKE 'exam_profile_json';` 有列；`prompt_template` 有 3 条新提示词 |
| C2 | 粘贴 7 个主文件 + `ExamTypeConfigMapper` | `mvn -q -DskipTests compile` 通过 |
| C3 | 按 §3.0 → §3.11 顺序改 | 编译通过；`mvn test` 仅需更新 5.9 的旧断言 |
| C3-补 | 更新 `StageHandlerTest.goalTypeMapping` | `EXAM/SKILL` → `POSTGRAD/OTHER` |
| C5 | 粘贴 8 个测试 | `mvn test` 新增用例全绿 |
| C4 | 粘贴 4 个 Vue + 改 `StageControl.vue`、`chatText.js` | `npm run build` 通过；`VITE_PLAN_CHAT_MOCK=false` 走真链路 |

### 6.0 需要同步更新的旧测试（2 处）

**① `StageHandlerTest.goalTypeMapping`** 的 3 行断言改为：

```java
        var postgrad = com.timeplanner.plan.chat.stage.handler.GoalTypeHandler.match("想考研上岸");
        assertNotNull(postgrad);
        assertEquals("POSTGRAD", postgrad.code());

        var other = com.timeplanner.plan.chat.stage.handler.GoalTypeHandler.match("想练吉他");
        assertNotNull(other);
        assertEquals("OTHER", other.code());

        assertNull(com.timeplanner.plan.chat.stage.handler.GoalTypeHandler.match("你好"));
```

**② `ChatSessionConcurrencyTest`** 里 `new PlanChatService(...)` 补最后一个参数：

```java
        return new PlanChatService(sessionMapper, messageMapper, planMapper, commitService,
                generateTx, planGenerateService, new StageHandlerRegistry(List.of(stub)), llm, 30, 3,
                new ChatConfirmOps(mock(ExamTypeService.class), mock(ExamProfileService.class)));
```

补 import：

```java
import com.timeplanner.plan.chat.service.ExamProfileService;
import com.timeplanner.plan.chat.service.ExamTypeService;
```

### 6.1 真链路冒烟（必须逐条走）

1. 新建会话 → 四卡片；
2. 点「考研」→ 进 GOAL_DETAIL；
3. 输入"深圳大学 计算机 软件工程 2027"→ 进 EXAM_PROFILE；
4. 字段卡补齐 → 输入"政治｜英语一｜数学一｜专业课"→ 确认卡；
5. 点「确认科目并继续」→ SUBJECT_CONFIRM，科目已投影；
6. 日期 / 每周投入 / 基础水平（选"不确定/跳过"）→ 教材跳过 → 摘要；
7. 摘要确认生成 → `study_plan.goal_type = EXAM`、`base_level = ZERO`；
8. 点「其他学习目标」→ 走旧 `inferSubjects` 路径，不进 EXAM_PROFILE；
9. 旧会话（goalType=EXAM/SKILL）恢复 → 能走完并生成，`study_plan.goal_type` 与改造前一致；
10. 人为把 `exam_profile_json.subjects` 改成与 `slots.subjects` 不一致 → 生成被拦截并回退 SUBJECT_CONFIRM。

### 6.2 已知边界（如实说明，别在答辩里说成已支持）

- `bySubject / weakness / passedExams / CHAT_ASSESS_PARSED / AssessBySubjectCard` **不在本轮**；
- 考试信息**不进入** `PlanContext` / LLM 提示词，生成侧仍只消费 `goalType/subjects/baseLevel/...`；
- 只有 `overall` 经 `plan.base_level` 进入生成链路；`RULE` 生成器不读 `base_level`，不得宣称 RULE 按基础个性化；
- 证书分支只有教资走"学段 → 科目提示"完整样例，其余证书为"配置就绪、手动输入为主"；
- 不联网：考研科目完全靠用户手动输入兜底。

---

## 7. 一句话总结

本轮把"目标大类（四类）→ 具体考试（exam_code）→ 考试信息（字段 + 科目，手动输入、未核验）"接进现有对话状态机；**生成入口仍唯一在 SUMMARY_CONFIRM**，生成器契约（`study_plan.goal_type=EXAM/SKILL`）零改动；`overall→base_level`、跳过→`ZERO` 是唯一进入生成侧的新语义。


