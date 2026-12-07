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
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.mapper.ExamTypeConfigMapper;
import com.timeplanner.plan.mapper.PlanChatMessageMapper;
import com.timeplanner.plan.mapper.PlanChatSessionMapper;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 模块 D v2 第四波：四六级（CET）纵深场景（纯单元，不起 Spring、不连库）。
 * 覆盖：种子配置解析、判型关键词与"四六级"歧义追问、维度逐问（无 stage/examScope/passedSubjects）、
 *      通用维度（history）落 exam_dimensions、三模块科目建议、syllabus 通用说明渲染、落库科目与维度真值。
 */
class ExamCetScenarioTest {

    private ExamTypeService examTypes;
    private ExamProfileService profiles;
    private ExamDimensionFlow flow;

    private PlanChatSessionMapper sessionMapper;
    private PlanChatMessageMapper messageMapper;
    private StudyPlanMapper planMapper;

    @BeforeEach
    void setUp() {
        ExamTypeConfigMapper mapper = mock(ExamTypeConfigMapper.class);
        examTypes = new ExamTypeService(mapper, new ObjectMapper());
        profiles = new ExamProfileService(new ObjectMapper());
        flow = new ExamDimensionFlow(examTypes);
        when(mapper.selectActive()).thenReturn(List.of(cetRow("CET_4", "大学英语四级考试", 31),
                cetRow("CET_6", "大学英语六级考试", 32)));
        sessionMapper = mock(PlanChatSessionMapper.class);
        messageMapper = mock(PlanChatMessageMapper.class);
        planMapper = mock(StudyPlanMapper.class);
    }

    /* ------------------------------ 配置与判型 ------------------------------ */

    @Test
    @DisplayName("CET 种子：2 个维度（分数档 / 历史成绩）、3 个诊断模块、预算 12、三模块科目建议")
    void cetSeedParsed() {
        ExamTypeService.ExamTypeConfig cfg = examTypes.get("CET_4");
        assertNotNull(cfg);
        assertEquals("大学英语四级考试", cfg.displayName());
        assertEquals(2, cfg.dimensions().size());
        assertEquals("intensity", cfg.dimensions().get(0).key());
        assertEquals(List.of("425 险过", "500 稳妥", "550+ 冲高分"), cfg.dimensions().get(0).options());
        assertEquals("history", cfg.dimensions().get(1).key());
        assertEquals(List.of("听力", "阅读", "写作与翻译"), cfg.diagnosisModules());
        assertEquals(12, cfg.dialogueBudget());
        assertEquals(List.of("听力", "阅读", "写作与翻译"), examTypes.subjectSuggestion(cfg, Map.of()));
        assertTrue(examTypes.supportedExamList().contains("大学英语四级考试"));
        assertTrue(examTypes.supportedExamList().contains("大学英语六级考试"));
    }

    @Test
    @DisplayName("判型关键词：四级/六级/CET4/CET-6 命中；四六级歧义单独判定；CPA 仍不支持")
    void resolveCetExamCode() {
        assertEquals("CET_4", examTypes.resolveExamCode("CERT", "想考四级"));
        assertEquals("CET_4", examTypes.resolveExamCode("CERT", "CET4 12 月考"));
        assertEquals("CET_6", examTypes.resolveExamCode("CERT", "六级刷分"));
        assertEquals("CET_6", examTypes.resolveExamCode("CERT", "CET-6"));
        assertNull(examTypes.resolveExamCode("CERT", "考 CPA"));
    }

    @Test
    @DisplayName("四六级歧义：只说四六级需追问；已指明单场或两场都要则不追问")
    void cetAmbiguity() {
        assertTrue(examTypes.cetAmbiguous("今年考四六级"));
        assertTrue(examTypes.cetAmbiguous("46级过一下"));
        assertFalse(examTypes.cetAmbiguous("四六级里的四级"));
        assertFalse(examTypes.cetAmbiguous("四级和六级都考"));
        assertFalse(examTypes.cetAmbiguous("教资笔试"));
    }

    @Test
    @DisplayName("GOAL_DETAIL 遇到四六级歧义：追问一次、不写槽位、不进 EXAM_PROFILE")
    void goalDetailAsksWhenAmbiguous() {
        com.timeplanner.plan.chat.stage.handler.GoalDetailHandler handler =
                new com.timeplanner.plan.chat.stage.handler.GoalDetailHandler(
                        mock(com.timeplanner.plan.chat.llm.ChatLlmService.class), examTypes, profiles);
        Turn turn = turnAt(ChatStage.GOAL_DETAIL, "想考四六级");
        // 歧义分支不写任何槽位：目标详情保持未填
        turn.slots().remove(ChatSlotCodec.GOAL_DETAIL);

        handler.handle(turn);

        assertEquals(ChatStage.GOAL_DETAIL, turn.stage());
        assertEquals(StageTexts.CET_AMBIGUOUS_ASK, turn.lines().get(0).content());
        assertNull(ChatSlotCodec.goalDetail(turn.slots()));
    }

    /* ------------------------------ 维度逐问 ------------------------------ */

    @Test
    @DisplayName("CET 维度逐问：跳过 stage/examScope/passedSubjects，只问 intensity → history")
    void cetAsksOnlyDeclaredDimensions() {
        ExamTypeService.ExamTypeConfig cfg = examTypes.get("CET_4");
        Map<String, Object> slots = ChatSlotCodec.empty();
        Map<String, String> fields = new LinkedHashMap<>();

        ExamDimensionFlow.Pending p1 = flow.next(cfg, slots, fields);
        assertEquals("intensity", p1.key());
        assertEquals(StageTexts.INTENSITY_ASK, flow.askText(p1));

        flow.write("intensity", "500 稳妥", slots, fields);
        ExamDimensionFlow.Pending p2 = flow.next(cfg, slots, fields);
        assertEquals("history", p2.key());
        assertEquals(List.of("没考过", "考过 425 以下", "425~499", "500~549", "550+"), p2.options());

        flow.write("history", "500~549", slots, fields);
        assertNull(flow.next(cfg, slots, fields));

        // 通用维度落 exam_dimensions，参与持久化与提示词
        assertEquals("500~549", ChatSlotCodec.examDimensions(slots).get("history"));
        assertEquals("500 稳妥", ChatSlotCodec.examDimensions(slots).get("intensity"));
    }

    @Test
    @DisplayName("通用维度走槽位 _dims：序列化后可恢复，空白值清除、固定维度不受影响")
    void extraDimensionSurvivesRoundTrip() {
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putExtraDim(slots, "history", "没考过");
        ChatSlotCodec.putIntensity(slots, "550+ 冲高分");

        Map<String, Object> restored = ChatSlotCodec.parse(ChatSlotCodec.toJson(slots));

        assertEquals("没考过", ChatSlotCodec.extraDim(restored, "history"));
        assertEquals("550+ 冲高分", ChatSlotCodec.intensity(restored));
        // 固定维度不写进 _dims 容器，避免同名覆盖
        assertTrue(ChatSlotCodec.extraDims(restored).keySet().stream().noneMatch("intensity"::equals));

        ChatSlotCodec.putExtraDim(restored, "history", "");
        assertNull(ChatSlotCodec.extraDim(ChatSlotCodec.parse(ChatSlotCodec.toJson(restored)), "history"));
    }

    @Test
    @DisplayName("CET_EXAM_PROFILE 首帧问分数档（不是学段）")
    void handlerAsksIntensityFirst() {
        ExamProfileHandler handler = new ExamProfileHandler(examTypes, profiles, flow);
        Turn turn = turnAt(ChatStage.EXAM_PROFILE, "继续");

        handler.handle(turn);

        assertEquals(ChatStage.EXAM_PROFILE, turn.stage());
        assertEquals(StageTexts.INTENSITY_ASK, turn.lines().get(0).content());
    }

    @Test
    @DisplayName("CPA 等未配置考试：礼貌拒绝并展示支持列表（含四六级），不推进")
    void unsupportedExamStillRejected() {
        ExamProfileHandler handler = new ExamProfileHandler(examTypes, profiles, flow);
        Turn turn = turnAt(ChatStage.EXAM_PROFILE, "继续");
        ChatSlotCodec.putGoalDetail(turn.slots(), "考 CPA");
        ChatSlotCodec.putTitle(turn.slots(), "CPA 备考");

        handler.handle(turn);

        String said = turn.lines().get(0).content();
        assertTrue(said.contains("大学英语四级考试"));
        assertFalse(said.contains("CPA 计划"));
    }

    /* ------------------------------ 大纲与落库 ------------------------------ */

    @Test
    @DisplayName("syllabus：顶层 _meta 恒定渲染（710 分制/425/三态锚点），科目只渲染待考项")
    void syllabusMetaRendered() {
        ExamTypeService.ExamTypeConfig cfg = examTypes.get("CET_4");

        String text = examTypes.defaultSyllabusText(cfg, List.of("听力"));

        assertTrue(text.contains("710 分制"));
        assertTrue(text.contains("425"));
        assertTrue(text.contains("正确率"));
        assertTrue(text.contains("短篇新闻"));
        assertFalse(text.contains("仔细阅读"));
    }

    @Test
    @DisplayName("四级端到端（到落库）：判型 CET_4 → 维度齐 → 科目三模块 → exam_dimensions 含 intensity/history")
    void cet4PrepareCreatesPlan() {
        StudyPlan plan = prepareAndCapture(cetSlots("CET_4", "425 险过", "没考过"));

        assertEquals("EXAM", plan.getGoalType());
        assertEquals(List.of("听力", "阅读", "写作与翻译"), plan.getSubjects());
        assertEquals("425 险过", plan.getExamDimensions().get("intensity"));
        assertEquals("没考过", plan.getExamDimensions().get("history"));
    }

    @Test
    @DisplayName("六级端到端（到落库）：判型 CET_6 → 科目三模块 → 分数档真值落库")
    void cet6PrepareCreatesPlan() {
        StudyPlan plan = prepareAndCapture(cetSlots("CET_6", "550+ 冲高分", "500~549"));

        assertEquals(List.of("听力", "阅读", "写作与翻译"), plan.getSubjects());
        assertEquals("550+ 冲高分", plan.getExamDimensions().get("intensity"));
        assertEquals("500~549", plan.getExamDimensions().get("history"));
    }

    /* ------------------------------ 测试数据 ------------------------------ */

    private StudyPlan prepareAndCapture(Map<String, Object> slots) {
        PlanChatSession session = new PlanChatSession();
        session.setId(1L);
        session.setUserId(2L);
        session.setStatus(PlanChatSession.STATUS_OPEN);
        session.setStage(ChatStage.SUMMARY_CONFIRM.name());
        session.setSlots(ChatSlotCodec.toJson(slots));
        session.setVersion(3);
        session.setMsgCount(1);
        session.setDegraded(0);
        session.setDegradeStreak(0);
        when(sessionMapper.selectByIdForUpdate(1L)).thenReturn(session);
        when(sessionMapper.casUpdate(anyLong(), anyInt(), anyString(), anyString(), any(), anyString(),
                anyInt(), anyInt(), anyInt())).thenReturn(1);

        PlanChatGenerateService service = new PlanChatGenerateService(sessionMapper, messageMapper, planMapper, 20);
        PlanChatGenerateService.Outcome out = service.prepare(2L, 1L);

        assertTrue(out.launch());
        ArgumentCaptor<StudyPlan> captor = ArgumentCaptor.forClass(StudyPlan.class);
        verify(planMapper).insert(captor.capture());
        return captor.getValue();
    }

    private static Map<String, Object> cetSlots(String examCode, String intensity, String history) {
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putGoalType(slots, "CERT", "资格证书");
        ChatSlotCodec.putTitle(slots, examCode.equals("CET_4") ? "四级备考" : "六级备考");
        ChatSlotCodec.putGoalDetail(slots, examCode.equals("CET_4") ? "大学英语四级" : "大学英语六级");
        ChatSlotCodec.putSubjects(slots, List.of("听力", "阅读", "写作与翻译"));
        ChatSlotCodec.putDeadline(slots, LocalDate.now().plusDays(60));
        ChatSlotCodec.putWeeklyHours(slots, new BigDecimal("10"));
        ChatSlotCodec.putBaseLevel(slots, "BASIC");
        ChatSlotCodec.putIntensity(slots, intensity);
        ChatSlotCodec.putExtraDim(slots, "history", history);
        return slots;
    }

    private static Turn turnAt(ChatStage stage, String text) {
        PlanChatSession session = mock(PlanChatSession.class);
        when(session.getStage()).thenReturn(stage.name());
        when(session.getExamProfileJson()).thenReturn(null);
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putGoalType(slots, "CERT", "资格证书");
        ChatSlotCodec.putTitle(slots, "四级备考");
        ChatSlotCodec.putGoalDetail(slots, "大学英语四级");
        return new Turn(session, slots, text, false, LocalDate.now());
    }

    /** 精简 CET 配置行（字段名与 exam_type_config 列一致） */
    private static Map<String, Object> cetRow(String code, String name, int sort) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("target_type", "CERT");
        r.put("exam_code", code);
        r.put("display_name", name);
        r.put("required_fields", "[]");
        r.put("optional_fields", "[]");
        r.put("subject_suggestion", "[\"听力\",\"阅读\",\"写作与翻译\"]");
        r.put("prompt_template_code", "EXAM_PLAN");
        r.put("dimensions", "["
                + "{\"key\":\"intensity\",\"label\":\"目标分数档\",\"options\":[\"425 险过\",\"500 稳妥\",\"550+ 冲高分\"],\"multi\":false},"
                + "{\"key\":\"history\",\"label\":\"历史成绩\",\"options\":[\"没考过\",\"考过 425 以下\",\"425~499\",\"500~549\",\"550+\"],\"multi\":false}"
                + "]");
        r.put("diagnosis_modules", "[\"听力\",\"阅读\",\"写作与翻译\"]");
        r.put("syllabus", "{"
                + "\"_meta\":{\"name\":\"考试说明\",\"placeholder\":true,"
                + "\"hint\":\"710 分制，425 分及格；分模块自评锚点：没学过≈正确率<50%。\"},"
                + "\"听力\":{\"modules\":[{\"name\":\"短篇新闻\",\"weight\":7,\"chapters\":[\"新闻导语抓取\"]}]},"
                + "\"阅读\":{\"modules\":[{\"name\":\"仔细阅读\",\"weight\":20,\"chapters\":[\"细节题定位\"]}]},"
                + "\"写作与翻译\":{\"modules\":[{\"name\":\"短文写作\",\"weight\":15,\"chapters\":[\"限时成文\"]}]}"
                + "}");
        r.put("dialogue_budget", 12);
        r.put("sort_order", sort);
        return r;
    }
}
