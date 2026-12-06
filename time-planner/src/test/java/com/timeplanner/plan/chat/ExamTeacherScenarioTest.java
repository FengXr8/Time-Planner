package com.timeplanner.plan.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.timeplanner.plan.chat.entity.PlanChatSession;
import com.timeplanner.plan.chat.service.ExamDimensionFlow;
import com.timeplanner.plan.chat.service.ExamProfileService;
import com.timeplanner.plan.chat.service.ExamTypeService;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import com.timeplanner.plan.chat.stage.handler.ExamProfileHandler;
import com.timeplanner.plan.dto.PlanContext;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.mapper.ExamTypeConfigMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 模块 D v2 第二波：教资纵深场景（纯单元，不起 Spring、不连库）。
 * 覆盖：种子配置解析（dimensions/diagnosis_modules/syllabus/dialogue_budget）、
 * 维度逐问顺序、面试段拒绝、已过科目剔除、PlanContext 维度真值注入。
 */
class ExamTeacherScenarioTest {

    private ExamTypeConfigMapper mapper;
    private ExamTypeService examTypes;
    private ExamProfileService profiles;
    private ExamDimensionFlow flow;

    @BeforeEach
    void setUp() {
        mapper = mock(ExamTypeConfigMapper.class);
        examTypes = new ExamTypeService(mapper, new ObjectMapper());
        profiles = new ExamProfileService(new ObjectMapper());
        flow = new ExamDimensionFlow(examTypes);
        when(mapper.selectActive()).thenReturn(List.of(teacherRow()));
    }

    /* ------------------------------ 种子配置解析 ------------------------------ */

    @Test
    @DisplayName("教资种子：四学段 + 4 维度顺序 + 轮数预算 15 + 诊断模块 3 个（测试用精简行）")
    void teacherSeedParsed() {
        ExamTypeService.ExamTypeConfig cfg = examTypes.get("CERT_TEACHER");
        assertNotNull(cfg);
        assertEquals(4, cfg.dimensions().size());
        assertEquals("stage", cfg.dimensions().get(0).key());
        assertEquals(List.of("幼儿园", "小学", "初中", "高中"), cfg.dimensions().get(0).options());
        assertEquals("examScope", cfg.dimensions().get(1).key());
        assertEquals("passedSubjects", cfg.dimensions().get(2).key());
        assertTrue(cfg.dimensions().get(2).multi());
        assertEquals("intensity", cfg.dimensions().get(3).key());
        assertEquals(List.of("职业理念", "教育法律法规", "基本能力"), cfg.diagnosisModules());
        assertEquals(15, cfg.dialogueBudget());
    }

    @Test
    @DisplayName("节级大纲渲染为默认材料：含模块名与分值权重，placeholder 科目输出提示")
    void syllabusRenderedAsDefaultMaterial() {
        ExamTypeService.ExamTypeConfig cfg = examTypes.get("CERT_TEACHER");

        String text = examTypes.defaultSyllabusText(cfg, List.of("综合素质"));

        assertTrue(text.contains("科目一 综合素质"));
        assertTrue(text.contains("职业理念"));
        assertTrue(text.contains("约15%"));
        assertTrue(text.contains("教育观"));
        assertFalse(text.contains("科目二"));  // 只渲染待考科目
    }

    @Test
    @DisplayName("科目三为框架占位：渲染 hint 而不是章节")
    void placeholderSubjectRendersHint() {
        ExamTypeService.ExamTypeConfig cfg = examTypes.get("CERT_TEACHER");

        String text = examTypes.defaultSyllabusText(cfg, List.of("学科知识"));

        assertTrue(text.contains("仅提供框架"));
        assertTrue(text.contains("学科知识"));
    }

    /* ------------------------------ 维度逐问 ------------------------------ */

    @Test
    @DisplayName("维度按配置顺序逐问：stage → examScope → passedSubjects → intensity → 全部已填返回 null")
    void dimensionsAskedInConfiguredOrder() {
        ExamTypeService.ExamTypeConfig cfg = examTypes.get("CERT_TEACHER");
        Map<String, Object> slots = ChatSlotCodec.empty();
        Map<String, String> fields = new LinkedHashMap<>();

        ExamDimensionFlow.Pending p1 = flow.next(cfg, slots, fields);
        assertEquals("stage", p1.key());
        assertEquals(StageTexts.STAGE_ASK, flow.askText(p1));

        flow.write("stage", "小学", slots, fields);
        assertEquals("小学", fields.get("stage"));
        ExamDimensionFlow.Pending p2 = flow.next(cfg, slots, fields);
        assertEquals("examScope", p2.key());
        assertEquals(StageTexts.EXAM_SCOPE_ASK, flow.askText(p2));

        flow.write("examScope", "笔试", slots, fields);
        ExamDimensionFlow.Pending p3 = flow.next(cfg, slots, fields);
        assertEquals("passedSubjects", p3.key());

        flow.write("passedSubjects", "科目一 综合素质", slots, fields);
        ExamDimensionFlow.Pending p4 = flow.next(cfg, slots, fields);
        assertEquals("intensity", p4.key());

        flow.write("intensity", "全过", slots, fields);
        assertNull(flow.next(cfg, slots, fields));
    }

    @Test
    @DisplayName("已过科目选项按学段收敛：小学无科目三，初中含科目三")
    void passedSubjectsOptionsFollowStage() {
        ExamTypeService.ExamTypeConfig cfg = examTypes.get("CERT_TEACHER");

        Map<String, Object> slots = ChatSlotCodec.empty();
        Map<String, String> fields = new LinkedHashMap<>();
        flow.write("stage", "小学", slots, fields);
        flow.write("examScope", "笔试", slots, fields);
        ExamDimensionFlow.Pending primary = flow.next(cfg, slots, fields);
        assertEquals("passedSubjects", primary.key());
        assertFalse(primary.options().contains("学科知识与教学能力"));

        Map<String, Object> juniorSlots = ChatSlotCodec.empty();
        Map<String, String> juniorFields = new LinkedHashMap<>();
        flow.write("stage", "初中", juniorSlots, juniorFields);
        flow.write("examScope", "笔试", juniorSlots, juniorFields);
        ExamDimensionFlow.Pending junior = flow.next(cfg, juniorSlots, juniorFields);
        assertEquals("passedSubjects", junior.key());
        assertTrue(junior.options().contains("学科知识与教学能力"));
    }

    @Test
    @DisplayName("备考段仅笔试：面试/全流程判定为不支持，笔试与空值支持")
    void examScopeSupportRule() {
        assertTrue(ExamDimensionFlow.scopeSupported("笔试"));
        assertTrue(ExamDimensionFlow.scopeSupported(""));
        assertFalse(ExamDimensionFlow.scopeSupported("面试"));
        assertFalse(ExamDimensionFlow.scopeSupported("全流程"));
    }

    /* ------------------------------ 已过科目剔除 ------------------------------ */

    @Test
    @DisplayName("已过科目从待考科目剔除（名称包含匹配），全部已过时返回空列表（由守卫拦截，见 PassedSubjectsGuardTest）")
    void subjectsExcludingPassed() {
        List<String> subjects = List.of("综合素质", "教育知识与能力", "学科知识与教学能力");

        assertEquals(List.of("教育知识与能力", "学科知识与教学能力"),
                ChatSlotCodec.subjectsExcludingPassed(subjects, "科目一 综合素质"));
        assertEquals(subjects, ChatSlotCodec.subjectsExcludingPassed(subjects, ""));
        assertTrue(ChatSlotCodec.subjectsExcludingPassed(
                subjects, "综合素质、教育知识与能力、学科知识与教学能力").isEmpty());
    }

    /* ------------------------------ PlanContext 真值 ------------------------------ */

    @Test
    @DisplayName("PlanContext.from 从 study_plan.exam_dimensions 取 5 个维度真值，缺失键为空串")
    void planContextReadsExamDimensions() {
        StudyPlan plan = new StudyPlan();
        plan.setId(9L);
        plan.setUserId(1L);
        plan.setTitle("教资笔试");
        plan.setGoalType(StudyPlan.GOAL_TYPE_EXAM);
        plan.setDeadline(LocalDate.now().plusDays(60));
        plan.setWeeklyHours(new BigDecimal("14"));
        plan.setBaseLevel(StudyPlan.BASE_BASIC);
        plan.setSubjects(List.of("综合素质"));
        plan.setExamDimensions(Map.of("stage", "高中", "examScope", "笔试",
                "passedSubjects", "科目一 综合素质", "intensity", "全过"));

        PlanContext ctx = PlanContext.from(plan);

        assertEquals("高中", ctx.stage());
        assertEquals("笔试", ctx.examScope());
        assertEquals("科目一 综合素质", ctx.passedSubjects());
        assertEquals("全过", ctx.intensity());
        assertEquals("", ctx.moduleDiagnosis());
        assertEquals("高中", ctx.toMap().get("stage"));
        assertEquals("", ctx.toMap().get("moduleDiagnosis"));
    }

    /* ------------------------------ ExamProfileHandler 驱动 ------------------------------ */

    @Test
    @DisplayName("EXAM_PROFILE 进入即问第一个维度（学段），不提前问科目")
    void handlerAsksFirstDimension() {
        ExamProfileHandler handler = new ExamProfileHandler(examTypes, profiles, flow);
        Turn turn = turnAt(ChatStage.EXAM_PROFILE);

        handler.handle(turn);

        assertEquals(ChatStage.EXAM_PROFILE, turn.stage());
        assertEquals(StageTexts.STAGE_ASK, turn.lines().get(0).content());
    }

    @Test
    @DisplayName("维度填齐后进入科目输入（EXAM_PROFILE_SUBJECTS_ASK）")
    void handlerAsksSubjectsAfterDimensions() {
        ExamProfileHandler handler = new ExamProfileHandler(examTypes, profiles, flow);
        Turn turn = turnAt(ChatStage.EXAM_PROFILE, "");
        ChatSlotCodec.putStage(turn.slots(), "小学");
        ChatSlotCodec.putExamScope(turn.slots(), "笔试");
        ChatSlotCodec.putPassedSubjects(turn.slots(), "无");
        ChatSlotCodec.putIntensity(turn.slots(), "全过");

        handler.handle(turn);

        assertEquals(StageTexts.EXAM_PROFILE_SUBJECTS_ASK, turn.lines().get(0).content());
    }

    /* ------------------------------ ChatConfirmOps 维度提交 ------------------------------ */

    @Test
    @DisplayName("提交面试段：礼貌拒绝、清空该值、阶段不推进")
    void rejectInterviewScope() {
        ChatConfirmOps ops = new ChatConfirmOps(examTypes, profiles, flow);
        Turn turn = turnAt(ChatStage.EXAM_PROFILE);
        ChatSlotCodec.putStage(turn.slots(), "小学");

        ops.apply(turn, "SET_EXAM_DIMENSIONS", Map.of("examScope", "面试"));

        assertEquals(ChatStage.EXAM_PROFILE, turn.stage());
        assertEquals(StageTexts.EXAM_SCOPE_UNSUPPORTED, turn.lines().get(0).content());
        assertNull(ChatSlotCodec.examScope(turn.slots()));
    }

    @Test
    @DisplayName("提交笔试：写入成功并追问下一个维度（已过科目）")
    void acceptWrittenScopeAndAskNext() {
        ChatConfirmOps ops = new ChatConfirmOps(examTypes, profiles, flow);
        Turn turn = turnAt(ChatStage.EXAM_PROFILE);
        ChatSlotCodec.putStage(turn.slots(), "小学");

        ops.apply(turn, "SET_EXAM_DIMENSIONS", Map.of("examScope", "笔试"));

        assertEquals("笔试", ChatSlotCodec.examScope(turn.slots()));
        assertEquals(StageTexts.PASSED_SUBJECTS_ASK, turn.lines().get(0).content());
    }

    /* ------------------------------ 测试数据 ------------------------------ */

    private static Turn turnAt(ChatStage stage) {
        return turnAt(stage, "继续");
    }

    private static Turn turnAt(ChatStage stage, String text) {
        PlanChatSession session = mock(PlanChatSession.class);
        when(session.getStage()).thenReturn(stage.name());
        when(session.getExamProfileJson()).thenReturn(null);
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putGoalType(slots, "CERT", "资格证书");
        ChatSlotCodec.putTitle(slots, "教资笔试");
        ChatSlotCodec.putGoalDetail(slots, "教资笔试");
        return new Turn(session, slots, text, false, LocalDate.now());
    }

    /** 精简教资配置行（字段名与 exam_type_config 列一致，覆盖第二波新增的 syllabus/dialogue_budget） */
    private static Map<String, Object> teacherRow() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("target_type", "CERT");
        r.put("exam_code", "CERT_TEACHER");
        r.put("display_name", "教师资格证");
        r.put("required_fields", "[\"stage\"]");
        r.put("optional_fields", "[\"subject\"]");
        r.put("subject_suggestion", null);
        r.put("prompt_template_code", "EXAM_PLAN");
        r.put("dimensions", "["
                + "{\"key\":\"stage\",\"label\":\"学段\",\"options\":[\"幼儿园\",\"小学\",\"初中\",\"高中\"],\"multi\":false},"
                + "{\"key\":\"examScope\",\"label\":\"备考段\",\"options\":[\"笔试\",\"面试\",\"全流程\"],\"multi\":false},"
                + "{\"key\":\"passedSubjects\",\"label\":\"已过科目\",\"options\":[\"科目一 综合素质\"],\"multi\":true},"
                + "{\"key\":\"intensity\",\"label\":\"目标强度\",\"options\":[\"全过\",\"分科求稳\"],\"multi\":false}"
                + "]");
        r.put("diagnosis_modules", "[\"职业理念\",\"教育法律法规\",\"基本能力\"]");
        r.put("syllabus", "{"
                + "\"科目一 综合素质\":{\"modules\":["
                + "{\"name\":\"职业理念\",\"weight\":15,\"chapters\":[\"教育观\",\"学生观\"]},"
                + "{\"name\":\"基本能力\",\"weight\":48,\"chapters\":[\"写作\"]}]},"
                + "\"科目二 教育知识与能力\":{\"modules\":["
                + "{\"name\":\"教育法律法规\",\"weight\":10,\"chapters\":[\"教育法\"]}]},"
                + "\"科目三 学科知识与教学能力\":{\"placeholder\":true,\"hint\":\"学科种类多，仅提供框架，请粘贴大纲\"}"
                + "}");
        r.put("dialogue_budget", 15);
        return r;
    }
}
