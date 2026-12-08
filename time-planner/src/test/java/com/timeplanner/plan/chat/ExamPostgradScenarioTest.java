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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 模块 D v2 第五波：考研（POSTGRAD_DEFAULT）纵深场景（纯单元，不起 Spring、不连库）。
 * 覆盖：五维度逐问（无 stage/passedSubjects）、卷种/专业课类型/备考轮次入库、
 *      通用维度注入提示词（{extraDimensions}）、自命题专业课 placeholder、判型从 UNSUPPORTED 转为可用。
 */
class ExamPostgradScenarioTest {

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
        when(mapper.selectActive()).thenReturn(List.of(postgradRow()));
        sessionMapper = mock(PlanChatSessionMapper.class);
        messageMapper = mock(PlanChatMessageMapper.class);
        planMapper = mock(StudyPlanMapper.class);
    }

    /* ------------------------------ 配置与判型 ------------------------------ */

    @Test
    @DisplayName("考研种子：五维度按序、四模块诊断、预算 14、四项科目兜底；判型不再是 UNSUPPORTED")
    void postgradSeedParsed() {
        ExamTypeService.ExamTypeConfig cfg = examTypes.get("POSTGRAD_DEFAULT");
        assertNotNull(cfg);
        assertEquals("全国硕士研究生招生考试", cfg.displayName());
        assertEquals(List.of("intensity", "mathType", "engType", "majorType", "attempt"),
                cfg.dimensions().stream().map(ExamTypeService.Dimension::key).toList());
        assertEquals(List.of("不考数学", "数学一", "数学二", "数学三"), cfg.dimensions().get(1).options());
        assertEquals(List.of("政治", "英语", "数学", "专业课"), cfg.diagnosisModules());
        assertEquals(14, cfg.dialogueBudget());
        assertEquals(List.of("政治", "英语", "数学", "专业课"), examTypes.subjectSuggestion(cfg, Map.of()));

        assertEquals("POSTGRAD_DEFAULT", examTypes.resolveExamCode("POSTGRAD", "考研"));
        assertNotNull(examTypes.get("POSTGRAD_DEFAULT"));
        assertTrue(examTypes.supportedExamList().contains("全国硕士研究生招生考试"));
    }

    @Test
    @DisplayName("考研维度逐问：跳过 stage/passedSubjects，依次问分数目标→数学→英语→专业课类型→轮次")
    void postgradAsksFiveDimensionsInOrder() {
        ExamTypeService.ExamTypeConfig cfg = examTypes.get("POSTGRAD_DEFAULT");
        Map<String, Object> slots = ChatSlotCodec.empty();
        Map<String, String> fields = new LinkedHashMap<>();

        ExamDimensionFlow.Pending p1 = flow.next(cfg, slots, fields);
        assertEquals("intensity", p1.key());
        assertEquals(StageTexts.INTENSITY_ASK, flow.askText(p1));

        flow.write("intensity", "冲复试线", slots, fields);
        assertEquals("mathType", flow.next(cfg, slots, fields).key());
        flow.write("mathType", "数学一", slots, fields);
        assertEquals("engType", flow.next(cfg, slots, fields).key());
        flow.write("engType", "英语一", slots, fields);
        assertEquals("majorType", flow.next(cfg, slots, fields).key());
        flow.write("majorType", "统考", slots, fields);
        assertEquals("attempt", flow.next(cfg, slots, fields).key());
        flow.write("attempt", "首战", slots, fields);

        assertNull(flow.next(cfg, slots, fields));
        Map<String, String> dims = ChatSlotCodec.examDimensions(slots);
        assertEquals("数学一", dims.get("mathType"));
        assertEquals("英语一", dims.get("engType"));
        assertEquals("统考", dims.get("majorType"));
        assertEquals("首战", dims.get("attempt"));
    }

    @Test
    @DisplayName("EXAM_PROFILE 首帧问目标强度（不是学段）")
    void handlerAsksIntensityFirst() {
        ExamProfileHandler handler = new ExamProfileHandler(examTypes, profiles, flow);
        Turn turn = turnAt("考研 408");

        handler.handle(turn);

        assertEquals(ChatStage.EXAM_PROFILE, turn.stage());
        assertEquals(StageTexts.INTENSITY_ASK, turn.lines().get(0).content());
    }

    /* ------------------------------ 三类端到端（到落库） ------------------------------ */

    @Test
    @DisplayName("① 考数学一 + 英一 + 统考(408)：四科目兜底、维度入库、通用维度注入提示词")
    void postgradWithMathAndUnifiedExam() {
        StudyPlan plan = prepareAndCapture(slots("冲复试线", "数学一", "英语一", "统考", "首战",
                List.of("政治", "英语", "数学", "专业课")));

        assertEquals("EXAM", plan.getGoalType());
        assertEquals(List.of("政治", "英语", "数学", "专业课"), plan.getSubjects());
        assertEquals("数学一", plan.getExamDimensions().get("mathType"));
        assertEquals("统考", plan.getExamDimensions().get("majorType"));

        // 通用维度进提示词（按键名排序），第五波注入缺口已打通
        assertEquals("attempt=首战；engType=英语一；majorType=统考；mathType=数学一",
                PlanContext.from(plan).toMap().get("extraDimensions"));
    }

    @Test
    @DisplayName("② 不考数学 + 英二 + 自命题：科目不含数学；专业课 placeholder 提示粘贴院校大纲")
    void postgradWithoutMathAndSelfDesigned() {
        StudyPlan plan = prepareAndCapture(slots("稳过国家线", "不考数学", "英语二", "自命题", "首战",
                List.of("政治", "英语", "专业课")));

        assertFalse(plan.getSubjects().contains("数学"));
        assertEquals("不考数学", plan.getExamDimensions().get("mathType"));
        assertEquals("自命题", plan.getExamDimensions().get("majorType"));

        String material = examTypes.defaultSyllabusText(examTypes.get("POSTGRAD_DEFAULT"),
                List.of("政治", "英语", "专业课"));
        assertTrue(material.contains("自命题"));
        assertTrue(material.contains("参考资料") || material.contains("参考书目"));
        assertFalse(material.contains("高等数学"));
    }

    @Test
    @DisplayName("③ 二战 + 冲高分安全区：轮次入库并在提示词中可见")
    void postgradSecondAttempt() {
        StudyPlan plan = prepareAndCapture(slots("冲高分安全区", "数学三", "英语二", "自命题", "二战及以上",
                List.of("政治", "英语", "数学", "专业课")));

        assertEquals("二战及以上", plan.getExamDimensions().get("attempt"));
        String extra = String.valueOf(PlanContext.from(plan).toMap().get("extraDimensions"));
        assertTrue(extra.contains("attempt=二战及以上"));
        assertTrue(extra.contains("mathType=数学三"));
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

    private static Map<String, Object> slots(String intensity, String mathType, String engType,
                                             String majorType, String attempt, List<String> subjects) {
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putGoalType(slots, "POSTGRAD", "考研");
        ChatSlotCodec.putTitle(slots, "考研备考");
        ChatSlotCodec.putGoalDetail(slots, "考研 408");
        ChatSlotCodec.putSubjects(slots, subjects);
        ChatSlotCodec.putDeadline(slots, LocalDate.now().plusDays(120));
        ChatSlotCodec.putWeeklyHours(slots, new BigDecimal("20"));
        ChatSlotCodec.putBaseLevel(slots, "BASIC");
        ChatSlotCodec.putIntensity(slots, intensity);
        ChatSlotCodec.putExtraDim(slots, "mathType", mathType);
        ChatSlotCodec.putExtraDim(slots, "engType", engType);
        ChatSlotCodec.putExtraDim(slots, "majorType", majorType);
        ChatSlotCodec.putExtraDim(slots, "attempt", attempt);
        return slots;
    }

    private static Turn turnAt(String text) {
        PlanChatSession session = mock(PlanChatSession.class);
        when(session.getStage()).thenReturn(ChatStage.EXAM_PROFILE.name());
        when(session.getExamProfileJson()).thenReturn(null);
        Map<String, Object> s = ChatSlotCodec.empty();
        ChatSlotCodec.putGoalType(s, "POSTGRAD", "考研");
        ChatSlotCodec.putTitle(s, "考研备考");
        ChatSlotCodec.putGoalDetail(s, text);
        return new Turn(session, s, text, false, LocalDate.now());
    }

    /** 精简考研配置行（字段名与 exam_type_config 列一致） */
    private static Map<String, Object> postgradRow() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("target_type", "POSTGRAD");
        r.put("exam_code", "POSTGRAD_DEFAULT");
        r.put("display_name", "全国硕士研究生招生考试");
        r.put("required_fields", "[]");
        r.put("optional_fields", "[]");
        r.put("subject_suggestion", "[\"政治\",\"英语\",\"数学\",\"专业课\"]");
        r.put("prompt_template_code", "EXAM_PLAN");
        r.put("dimensions", "["
                + "{\"key\":\"intensity\",\"label\":\"目标强度\",\"options\":[\"稳过国家线\",\"冲复试线\",\"冲高分安全区\"],\"multi\":false},"
                + "{\"key\":\"mathType\",\"label\":\"数学卷种\",\"options\":[\"不考数学\",\"数学一\",\"数学二\",\"数学三\"],\"multi\":false},"
                + "{\"key\":\"engType\",\"label\":\"英语卷种\",\"options\":[\"英语一\",\"英语二\"],\"multi\":false},"
                + "{\"key\":\"majorType\",\"label\":\"专业课类型\",\"options\":[\"统考\",\"自命题\"],\"multi\":false},"
                + "{\"key\":\"attempt\",\"label\":\"备考轮次\",\"options\":[\"首战\",\"二战及以上\"],\"multi\":false}"
                + "]");
        r.put("diagnosis_modules", "[\"政治\",\"英语\",\"数学\",\"专业课\"]");
        r.put("syllabus", "{"
                + "\"_meta\":{\"name\":\"考试说明\",\"placeholder\":true,"
                + "\"hint\":\"初试满分 500：政治 100、英语 100、数学 150、专业课 150；12 月下旬初试。\"},"
                + "\"政治\":{\"modules\":[{\"name\":\"马原\",\"weight\":24,\"chapters\":[\"唯物论与辩证法\"]}]},"
                + "\"英语\":{\"modules\":[{\"name\":\"阅读理解\",\"weight\":40,\"chapters\":[\"长难句拆解\"]}]},"
                + "\"数学\":{\"modules\":[{\"name\":\"高等数学\",\"weight\":80,\"chapters\":[\"极限与连续\"]}]},"
                + "\"专业课\":{\"placeholder\":true,"
                + "\"hint\":\"统考（如 408）按四门框架；自命题请粘贴目标院校考试大纲与参考书目，未获取真题时只排看书与框架\"}"
                + "}");
        r.put("dialogue_budget", 14);
        r.put("sort_order", 40);
        return r;
    }
}
