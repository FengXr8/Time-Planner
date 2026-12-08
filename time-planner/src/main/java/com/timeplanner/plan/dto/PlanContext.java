package com.timeplanner.plan.dto;

import com.timeplanner.plan.entity.StudyPlan;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 计划生成上下文（脱敏：toMap() 与提示词文本不含 userId/planId/username/nickname —— V9 红线）
 * userId/planId 仅供 llm_call_log 关联留痕，绝不进入提示词
 * budgetMinutes = weeklyHours × 剩余周数 × 60 × 0.9（留 10% 缓冲），服务端计算注入，不信任模型做算术
 */
public record PlanContext(
        String scene,               // EXAM / SKILL（对应 prompt_template.scene）
        String goalTitle,
        String goalType,            // EXAM / SKILL
        LocalDate deadline,
        long daysLeft,
        BigDecimal weeklyHours,
        int dailyMinutes,
        String baseLevel,
        List<String> subjects,
        String referenceMaterial,
        int budgetMinutes,
        Long userId,                // 仅日志关联，不进提示词
        Long planId,                // 仅日志关联，不进提示词
        // 模块 D v2：EXAM 专属采集维度（由 study_plan.exam_dimensions 注入，见 from()）
        String stage,
        String examScope,
        String passedSubjects,
        String intensity,
        String moduleDiagnosis,
        // 模块 D v2 第三波：SKILL 专属采集维度（练习频率偏好，{practiceFrequency}）
        String practiceFrequency,
        // 模块 D v2 第五波：配置声明的通用维度（键=值 串，{extraDimensions}），如考研卷种/专业课类型/备考轮次、CET 历史成绩
        String extraDimensions
) {

    /** 固定维度键：其余键一律视为配置声明的通用维度，序列化进 {extraDimensions} */
    private static final Set<String> FIXED_DIM_KEYS = Set.of(
            "stage", "examScope", "passedSubjects", "intensity", "moduleDiagnosis", "practiceFrequency");

    /** 兼容仅含固定维度的构造（第四波及以前调用点） */
    public PlanContext(String scene, String goalTitle, String goalType, LocalDate deadline, long daysLeft,
                       BigDecimal weeklyHours, int dailyMinutes, String baseLevel, List<String> subjects,
                       String referenceMaterial, int budgetMinutes, Long userId, Long planId,
                       String stage, String examScope, String passedSubjects, String intensity,
                       String moduleDiagnosis, String practiceFrequency) {
        this(scene, goalTitle, goalType, deadline, daysLeft, weeklyHours, dailyMinutes, baseLevel, subjects,
                referenceMaterial, budgetMinutes, userId, planId, stage, examScope, passedSubjects,
                intensity, moduleDiagnosis, practiceFrequency, "");
    }

    /** 由 study_plan 行构造（提示词渲染只取 toMap() 中的目标四元组与投入参数） */
    public static PlanContext from(StudyPlan p) {
        long daysLeft = ChronoUnit.DAYS.between(LocalDate.now(), p.getDeadline());
        if (daysLeft < 1) {
            daysLeft = 1;
        }
        long weeks = Math.max(1, daysLeft / 7);
        int budget = (int) (p.getWeeklyHours().doubleValue() * weeks * 60 * 0.9);
        int daily = (int) Math.round(p.getWeeklyHours().doubleValue() * 60 / 7);
        String scene = StudyPlan.GOAL_TYPE_SKILL.equals(p.getGoalType())
                ? StudyPlan.GOAL_TYPE_SKILL : StudyPlan.GOAL_TYPE_EXAM;
        Map<String, String> dims = p.getExamDimensions() == null ? Map.of() : p.getExamDimensions();
        return new PlanContext(scene, p.getTitle(), p.getGoalType(), p.getDeadline(), daysLeft,
                p.getWeeklyHours(), daily, p.getBaseLevel(),
                p.getSubjects() == null ? List.of() : p.getSubjects(),
                p.getReferenceMaterial() == null ? "" : p.getReferenceMaterial(),
                budget, p.getUserId(), p.getId(),
                dim(dims, "stage"), dim(dims, "examScope"), dim(dims, "passedSubjects"),
                dim(dims, "intensity"), dim(dims, "moduleDiagnosis"), dim(dims, "practiceFrequency"),
                extraDims(dims));
    }

    /** 通用维度序列化：键=值、按键名排序，空值丢弃；无内容返回空串（模板不会出现 null） */
    private static String extraDims(Map<String, String> dims) {
        return dims.entrySet().stream()
                .filter(e -> !FIXED_DIM_KEYS.contains(e.getKey()))
                .filter(e -> e.getValue() != null && !e.getValue().isBlank())
                .sorted(Map.Entry.comparingByKey())
                .map(e -> e.getKey() + "=" + e.getValue().trim())
                .collect(java.util.stream.Collectors.joining("；"));
    }

    /** 维度取值：缺失一律空串（模板占位符渲染不会出现 null） */
    private static String dim(Map<String, String> dims, String key) {
        String v = dims.get(key);
        return v == null ? "" : v;
    }

    /** 占位符渲染表（键与 prompt_template 的 {占位符} 一一对应） */
    public Map<String, Object> toMap() {
        Map<String, Object> m = new HashMap<>();
        m.put("goalTitle", goalTitle);
        m.put("goalType", goalType);
        m.put("deadline", deadline == null ? "" : deadline.toString());
        m.put("daysLeft", daysLeft);
        m.put("weeklyHours", weeklyHours);
        m.put("dailyMinutes", dailyMinutes);
        m.put("baseLevel", baseLevel);
        m.put("subjects", String.join("、", subjects));
        m.put("referenceMaterial", referenceMaterial);
        m.put("budgetMinutes", budgetMinutes);
        // v2 EXAM 专属采集维度占位符（本波为空，第二波持久化后注入实际值）
        m.put("stage", stage == null ? "" : stage);
        m.put("examScope", examScope == null ? "" : examScope);
        m.put("passedSubjects", passedSubjects == null ? "" : passedSubjects);
        m.put("intensity", intensity == null ? "" : intensity);
        m.put("moduleDiagnosis", moduleDiagnosis == null ? "" : moduleDiagnosis);
        // v2 SKILL 专属占位符（练习频率偏好）
        m.put("practiceFrequency", practiceFrequency == null ? "" : practiceFrequency);
        // v2 第五波：配置声明的通用维度（考研卷种/专业课类型/备考轮次，CET 历史成绩等）
        m.put("extraDimensions", extraDimensions == null ? "" : extraDimensions);
        return m;
    }
}
