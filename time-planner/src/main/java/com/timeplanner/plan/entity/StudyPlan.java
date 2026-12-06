package com.timeplanner.plan.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 学习计划主表（对应表 study_plan）
 * 状态机：GENERATING → DRAFT →（模块 E：CONFIRMED/PAUSED/COMPLETED），异常 → FAILED
 * generator 记录实际生成者（LLM/RULE），降级留痕用
 */
@Data
@TableName(value = "study_plan", autoResultMap = true)
public class StudyPlan {

    public static final String GOAL_TYPE_EXAM = "EXAM";
    public static final String GOAL_TYPE_SKILL = "SKILL";

    public static final String BASE_ZERO = "ZERO";
    public static final String BASE_BASIC = "BASIC";
    public static final String BASE_INTERMEDIATE = "INTERMEDIATE";
    public static final String BASE_ADVANCED = "ADVANCED";

    public static final String STATUS_GENERATING = "GENERATING";
    public static final String STATUS_DRAFT = "DRAFT";
    public static final String STATUS_CONFIRMED = "CONFIRMED";
    public static final String STATUS_PAUSED = "PAUSED";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_FAILED = "FAILED";

    public static final String GENERATOR_LLM = "LLM";
    public static final String GENERATOR_RULE = "RULE";

    /** 创建形态：AI 生成（表单/对话两条链路） */
    public static final String CREATE_MODE_AI_GENERATED = "AI_GENERATED";
    /** 创建形态：用户手填目标 + 阶段任务，不预先下发排期 */
    public static final String CREATE_MODE_MANUAL = "MANUAL";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** 目标标题（如：2027考研英语一） */
    private String title;

    /** EXAM / SKILL */
    private String goalType;

    /** 关联时间分类表（学习类，统计聚合用） */
    private Long categoryId;

    /** 考试/截止日期 */
    private LocalDate deadline;

    /** 每周可投入小时数 */
    private BigDecimal weeklyHours;

    /**
     * 周末（周六+周日）可投入小时数。
     * null：兼容存量计划，沿用 7 日均摊；
     * 0：周末不安排学习，容量全部分摊到 5 个周中日；
     * >0：周中容量 = (weeklyHours - weekendHours) * 60 / 5，周末容量 = weekendHours * 60 / 2。
     */
    private BigDecimal weekendHours;

    /** ZERO / BASIC / INTERMEDIATE / ADVANCED */
    private String baseLevel;

    /** 科目数组，JSON 列 */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<String> subjects;

    /** 参考资料/大纲要点 */
    private String referenceMaterial;

    /**
     * EXAM 专属采集维度键值（模块 D v2，配置声明驱动；表单通道为 null）。
     * 键：stage/examScope/passedSubjects/intensity/moduleDiagnosis —— 用单 JSON 列承载，
     * 新增考试维度时无需改表（维度集由 exam_type_config.dimensions 声明）。
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, String> examDimensions;

    /** 状态机 */
    private String status;

    /** 实际生成者：LLM / RULE / MANUAL */
    private String generator;

    /** 创建形态：AI_GENERATED / MANUAL */
    private String createMode;

    /** 当前生效版本（重排确认后 +1） */
    private Integer currentVersion;

    /** 对话通道来源会话（唯一键 uk_chat_session；表单通道为 NULL） */
    private Long chatSessionId;

    /** 生成授权令牌：对话触发路径写入，死任务接管用 CAS 递增（表单通道保持 0） */
    private Integer generationAttempt;

    /** 生成租约到期：只在对话触发路径写入（now()+20min），生成流程内部不更新 */
    private LocalDateTime generationLeaseUntil;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    @TableLogic
    private Integer deleted;
}
