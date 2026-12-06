package com.timeplanner.plan.chat;

import com.timeplanner.plan.chat.dto.ExamProfile;
import com.timeplanner.plan.chat.entity.PlanChatSession;
import com.timeplanner.plan.chat.service.ExamProfileService;
import com.timeplanner.plan.chat.service.ExamTypeService;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import com.timeplanner.plan.chat.stage.handler.DiagnosisHandler;
import com.timeplanner.plan.dto.PlanContext;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 模块 D v2 第一波 EXAM 骨架规格（纯单元，不起 Spring、不连库）。
 * 覆盖：新槽位往返与清洗、白名单判型（CPA 等 → null → UNSUPPORTED）、
 * 配置为空时维度/诊断静默跳过、PlanContext 新占位符、状态机 DIAGNOSIS 流转。
 */
class ExamV2SkeletonTest {

    private ExamTypeConfigMapper mapper;
    private ExamTypeService examTypes;

    @BeforeEach
    void setUp() {
        mapper = mock(ExamTypeConfigMapper.class);
        examTypes = new ExamTypeService(mapper, new ObjectMapper());
    }

    /* ------------------------------ 白名单判型（UNSUPPORTED 拦截） ------------------------------ */

    @Test
    @DisplayName("白名单外证书（CPA/CFA）resolveExamCode 返回 null，不落到教资")
    void unsupportedCertResolvesNull() {
        assertNull(examTypes.resolveExamCode("CERT", "我想考 CPA"));
        assertNull(examTypes.resolveExamCode("CERT", "备考 CFA，三级"));
        assertNull(examTypes.resolveExamCode("CERT", "一级建造师"));
    }

    @Test
    @DisplayName("白名单内证书仍正常解析：教资/四六级/普通话")
    void supportedCertResolves() {
        assertEquals("CERT_TEACHER", examTypes.resolveExamCode("CERT", "考教资"));
        assertEquals("CERT_TEACHER", examTypes.resolveExamCode("CERT", "教师资格证面试"));
        assertEquals("CET_6", examTypes.resolveExamCode("CERT", "英语六级"));
        assertEquals("CET_4", examTypes.resolveExamCode("CERT", "四级"));
        assertEquals("PSC", examTypes.resolveExamCode("CERT", "普通话考试"));
    }

    @Test
    @DisplayName("考研/考公等大类判型不回归")
    void majorCategoriesStillResolve() {
        assertEquals("POSTGRAD_DEFAULT", examTypes.resolveExamCode("POSTGRAD", "考研计算机"));
        assertEquals("CIVIL_NATIONAL", examTypes.resolveExamCode("CIVIL", "考公国考"));
    }

    @Test
    @DisplayName("白名单外目标：resolveExamCode→null 且 get→null，等价 config 缺失 → 下游 UNSUPPORTED")
    void unsupportedGoalHasNoConfig() {
        when(mapper.selectActive()).thenReturn(List.of());
        String code = examTypes.resolveExamCode("CERT", "考 CPA");
        assertNull(code);
        assertNull(examTypes.get(code));
    }

    @Test
    @DisplayName("UNSUPPORTED 话术礼貌且展示支持列表，空列表也非空")
    void unsupportedText() {
        String msg = StageTexts.unsupported(List.of("考研", "考公", "教资", "四六级"));
        assertTrue(msg.contains("考研"));
        assertTrue(msg.contains("教资"));
        assertTrue(msg.contains("四六级"));
        assertTrue(msg.contains("支持"));

        String empty = StageTexts.unsupported(List.of());
        assertNotNull(empty);
        assertFalse(empty.isBlank());
    }

    /* ------------------------------ 配置驱动：维度声明 + 空配置跳过 ------------------------------ */

    private Map<String, Object> row(String dimensions, String diagnosisModules) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("target_type", "CERT");
        r.put("exam_code", "CERT_TEACHER");
        r.put("display_name", "教师资格证");
        r.put("required_fields", "[]");
        r.put("optional_fields", "[]");
        r.put("subject_suggestion", "[]");
        r.put("prompt_template_code", "EXAM_PLAN");
        r.put("dimensions", dimensions);
        r.put("diagnosis_modules", diagnosisModules);
        return r;
    }

    @Test
    @DisplayName("dimensions 配置正确解析：key/label/options/multi")
    void dimensionsParsed() {
        String json = "[{\"key\":\"stage\",\"label\":\"学段\",\"options\":[\"幼儿园\",\"小学\"],\"multi\":false},"
                + "{\"key\":\"passedSubjects\",\"label\":\"已过科目\",\"options\":[\"综合素质\"],\"multi\":true}]";
        when(mapper.selectActive()).thenReturn(List.of(row(json, "[\"职业理念\"]")));
        ExamTypeService.ExamTypeConfig cfg = examTypes.get("CERT_TEACHER");

        assertEquals(2, cfg.dimensions().size());
        assertEquals("stage", cfg.dimensions().get(0).key());
        assertEquals("学段", cfg.dimensions().get(0).label());
        assertEquals(List.of("幼儿园", "小学"), cfg.dimensions().get(0).options());
        assertFalse(cfg.dimensions().get(0).multi());
        assertTrue(cfg.dimensions().get(1).multi());
        assertEquals(List.of("职业理念"), cfg.diagnosisModules());
    }

    @Test
    @DisplayName("dimensions 为空/脏数据时返回空列表 → 问句跳过（不抛异常）")
    void dimensionsEmptySkips() {
        when(mapper.selectActive()).thenReturn(List.of(row(null, "")));
        ExamTypeService.ExamTypeConfig cfg = examTypes.get("CERT_TEACHER");
        assertTrue(cfg.dimensions().isEmpty());
        assertTrue(cfg.diagnosisModules().isEmpty());

        when(mapper.selectActive()).thenReturn(List.of(row("not a json", "{bad")));
        ExamTypeService.ExamTypeConfig dirty = examTypes.get("CERT_TEACHER");
        assertTrue(dirty.dimensions().isEmpty());
        assertTrue(dirty.diagnosisModules().isEmpty());
    }

    /* ------------------------------ DiagnosisHandler：配置空跳过、非空渲染 ------------------------------ */

    private Turn turnAt(ChatStage stage) {
        PlanChatSession session = mock(PlanChatSession.class);
        when(session.getStage()).thenReturn(stage.name());
        when(session.getExamProfileJson()).thenReturn(null);
        return new Turn(session, ChatSlotCodec.empty(), "继续", false, LocalDate.now());
    }

    private ExamTypeService.ExamTypeConfig config(List<String> diagnosisModules) {
        return new ExamTypeService.ExamTypeConfig(
                "CERT", "CERT_TEACHER", "教资", List.of(), List.of(), List.of(),
                "EXAM_PLAN", List.of(), diagnosisModules == null ? List.of() : diagnosisModules,
                null, 0);
    }

    @Test
    @DisplayName("诊断配置为空：DiagnosisHandler 静默推进 MATERIAL（等价原流程）")
    void diagnosisEmptySkipsSilently() {
        ExamTypeService et = mock(ExamTypeService.class);
        ExamProfileService profiles = mock(ExamProfileService.class);
        when(profiles.read(any(), any())).thenReturn(new ExamProfile());
        when(et.resolveConfig(any(), any(), any())).thenReturn(config(List.of()));

        Turn turn = turnAt(ChatStage.DIAGNOSIS);
        new DiagnosisHandler(et, profiles).handle(turn);

        assertEquals(ChatStage.MATERIAL, turn.stage());
        assertTrue(turn.lines().isEmpty(), "跳过必须静默，无话术输出");
    }

    @Test
    @DisplayName("诊断配置非空：渲染网格话术并写入 examView，停留在 DIAGNOSIS")
    void diagnosisRendersGrid() {
        ExamTypeService et = mock(ExamTypeService.class);
        ExamProfileService profiles = mock(ExamProfileService.class);
        when(profiles.read(any(), any())).thenReturn(new ExamProfile());
        when(et.resolveConfig(any(), any(), any()))
                .thenReturn(config(List.of("职业理念", "教育法律法规")));

        Turn turn = turnAt(ChatStage.DIAGNOSIS);
        new DiagnosisHandler(et, profiles).handle(turn);

        assertEquals(ChatStage.DIAGNOSIS, turn.stage());
        assertFalse(turn.lines().isEmpty());
        Map<String, Object> view = ChatSlotCodec.examView(turn.slots());
        assertNotNull(view);
        assertEquals(List.of("职业理念", "教育法律法规"), view.get("diagnosisModules"));
    }

    /* ------------------------------ 新槽位：往返、清洗、白名单过滤 ------------------------------ */

    @Test
    @DisplayName("5 个新槽位写入/读取/往返，空白清除，超长截断，未知键被 parse 丢弃")
    void newSlotsRoundTrip() {
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putStage(slots, " 小学 ");
        ChatSlotCodec.putExamScope(slots, "笔试");
        ChatSlotCodec.putPassedSubjects(slots, "综合素质,教育知识与能力");
        ChatSlotCodec.putIntensity(slots, "全过");
        ChatSlotCodec.putModuleDiagnosis(slots, "职业理念:没学过,教育法律法规:学过忘了");

        assertEquals("小学", ChatSlotCodec.stage(slots));
        assertEquals("笔试", ChatSlotCodec.examScope(slots));
        assertEquals("综合素质,教育知识与能力", ChatSlotCodec.passedSubjects(slots));
        assertEquals("全过", ChatSlotCodec.intensity(slots));
        assertEquals("职业理念:没学过,教育法律法规:学过忘了", ChatSlotCodec.moduleDiagnosis(slots));

        // 空白清除
        ChatSlotCodec.putStage(slots, "   ");
        assertNull(ChatSlotCodec.stage(slots));

        // 超长截断
        ChatSlotCodec.putStage(slots, "x".repeat(200));
        assertEquals(ChatSlotCodec.STAGE_MAX, ChatSlotCodec.stage(slots).length());

        // 往返 + 未知键丢弃
        Map<String, Object> raw = new LinkedHashMap<>(slots);
        raw.put("examScope", "面试");
        raw.put("evil", "drop-me");
        Map<String, Object> parsed = ChatSlotCodec.parse(ChatJson.write(raw));
        assertEquals("面试", ChatSlotCodec.examScope(parsed));
        assertFalse(parsed.containsKey("evil"));
    }

    /* ------------------------------ PlanContext 新占位符 ------------------------------ */

    @Test
    @DisplayName("PlanContext.toMap 暴露 5 个新占位符，且不含 userId/planId 等敏感字段")
    void planContextPlaceholders() {
        PlanContext ctx = new PlanContext("EXAM", "教资备考", "EXAM",
                LocalDate.now().plusDays(30), 30, new BigDecimal("14"), 120, "BASIC",
                List.of("综合素质"), "", 20000, 1L, 2L,
                "小学", "笔试", "综合素质", "全过", "职业理念:没学过", "");

        Map<String, Object> m = ctx.toMap();
        assertEquals("小学", m.get("stage"));
        assertEquals("笔试", m.get("examScope"));
        assertEquals("综合素质", m.get("passedSubjects"));
        assertEquals("全过", m.get("intensity"));
        assertEquals("职业理念:没学过", m.get("moduleDiagnosis"));

        // V9 脱敏红线
        assertFalse(m.containsKey("userId"));
        assertFalse(m.containsKey("planId"));
        assertFalse(m.containsKey("username"));
    }

    @Test
    @DisplayName("PlanContext 新占位符未注入时渲染空串（本波骨架行为）")
    void planContextPlaceholdersDefaultEmpty() {
        PlanContext ctx = new PlanContext("EXAM", "考研", "EXAM",
                LocalDate.now().plusDays(30), 30, new BigDecimal("14"), 120, "BASIC",
                List.of("数学"), "", 20000, 1L, 2L, "", "", "", "", "", "");
        Map<String, Object> m = ctx.toMap();
        assertEquals("", m.get("stage"));
        assertEquals("", m.get("moduleDiagnosis"));
    }

    /* ------------------------------ 状态机 DIAGNOSIS 流转 ------------------------------ */

    @Test
    @DisplayName("状态机登记 ASSESS→DIAGNOSIS、DIAGNOSIS→MATERIAL，且 ASSESS→MATERIAL 跳过路径仍合法")
    void diagnosisTransitionsLegal() {
        assertTrue(PlanChatStateMachine.canTransit(ChatStage.ASSESS, ChatStage.DIAGNOSIS));
        assertTrue(PlanChatStateMachine.canTransit(ChatStage.DIAGNOSIS, ChatStage.MATERIAL));
        // 配置为空时的跳过路径必须仍然合法（不回归）
        assertTrue(PlanChatStateMachine.canTransit(ChatStage.ASSESS, ChatStage.MATERIAL));
        // 非法流转仍被拒
        assertFalse(PlanChatStateMachine.canTransit(ChatStage.DIAGNOSIS, ChatStage.GOAL_TYPE));
        assertFalse(PlanChatStateMachine.canTransit(ChatStage.MATERIAL, ChatStage.DIAGNOSIS));
    }
}
